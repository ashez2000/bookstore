# BookStore (Spring Boot Microservices)

A small learning project: three Spring Boot 4 services and one PostgreSQL instance.
It demonstrates a **synchronous orchestrated saga** for placing an order (reserve a book, pay, confirm), built so the transport can move to Kafka later.

## Services

| Service  | Port | Database   | Owns                                  |
|----------|------|------------|---------------------------------------|
| books    | 8080 | `books`    | books, stock, reservations            |
| orders   | 8081 | `orders`   | orders, saga orchestration            |
| payments | 8082 | `payments` | payments                              |

Each service has its own database, created by `docker/postgres/init.sql`. Schemas are managed by Flyway (`src/main/resources/db/migration`) and applied on service start.

## Order saga

`POST /api/orders` creates the order and runs the saga before it returns.

```
orders: save Order(PENDING)
  1. books:    reserve the book (stock - 1)        -> order RESERVED, amount = book price
  2. payments: charge the amount                   -> order PAID
  3. books:    confirm the reservation             -> order CONFIRMED

Failure at 1: order CANCELLED.
Failure at 2: books releases the reservation (stock restored), order CANCELLED.
```

The saga in `orders` only sends commands and reacts to replies (`orders/.../saga`). Books and payments handle each command idempotently per order id.
See [docs/roadmap.md](docs/roadmap.md) for the design and task history.

## Run

Requires Java 21+, Maven and Docker.

```bash
docker compose up -d                  # PostgreSQL and Zipkin, wait until healthy
mvn -q package -DskipTests

mvn -pl books spring-boot:run         # terminal 1
mvn -pl payments spring-boot:run      # terminal 2
mvn -pl orders spring-boot:run        # terminal 3
```

Settings come from environment variables with dev defaults: `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASSWORD` (all services), `BOOKS_URL`, `PAYMENTS_URL` (orders), `ZIPKIN_URL` (all services, default `http://localhost:9411/api/v2/spans`).

Reset all data: `docker compose down -v`.

## Try it

Ten books are seeded (ids 1 to 10) with stock 10 each. The only valid card pin is `2222-2222-2222-2222`.

```bash
order() { curl -s -X POST -H 'Content-Type: application/json' \
  -d "{\"bookId\":$1,\"pin\":\"$2\"}" localhost:8081/api/orders; echo; }
stock() { curl -s localhost:8080/api/books/$1 | grep -o '"stock":[0-9]*'; }
```

**Happy path.** The order ends `CONFIRMED` and stock drops by 1.
```bash
stock 1; order 1 2222-2222-2222-2222; stock 1
```

**Bad pin.** Payment fails, the reservation is released, the order ends `CANCELLED` with `failureReason: "Invalid card pin"`, and stock is unchanged.
```bash
stock 2; order 2 0000; stock 2
```

**Out of stock.** The eleventh order for the same book is `CANCELLED` with `Book is out of stock`.
```bash
for i in $(seq 11); do order 3 2222-2222-2222-2222; done
```

**Payments down.** Stop the payments service, then order. The order ends `CANCELLED` with `failureReason: "service unavailable"` and stock is restored.
```bash
order 4 2222-2222-2222-2222
```

Inspect results with `curl localhost:8081/api/orders` and `curl localhost:8082/api/payments/<orderId>`.

`POST /api/orders` returns 201 even when the order is `CANCELLED`. Read `status` and `failureReason` in the body.

## Observability
Spring Boot Actuator and Micrometer expose health and metrics. Micrometer Tracing sends traces to Zipkin, which `docker compose up -d` starts. Every request is traced, and Zipkin keeps traces in memory only.
| What    | Where |
|---------|-------|
| Health  | `localhost:<port>/actuator/health` (ports 8080, 8081, 8082) |
| Metrics | `localhost:<port>/actuator/metrics`, for example `/actuator/metrics/http.server.requests` |
| Traces  | Zipkin UI at http://localhost:9411 |
To follow one order: place it (see "Try it"), open Zipkin, set the service to `orders` and click "Run query". One trace holds the spans from `orders`, `books` and `payments`. A bad-pin order shows the `release` call too.
The trace id appears in log lines written during a request, as `[traceId-spanId]` after the thread name. Search the logs of all three services for the id shown in Zipkin. Lines logged outside a request, such as Hibernate `show-sql` output, have no id.
See [docs/observability-roadmap.md](docs/observability-roadmap.md) for the design and task history.
## Moving the saga to Kafka

The saga is split so only the transport changes:

1. In orders, add a `KafkaSagaTransport` implementing `SagaTransport`. `send` publishes the command to `books.commands` or `payments.commands`, keyed by order id.
2. In orders, add a `@KafkaListener` on a replies topic that calls `OrderSaga.onReply`.
3. In books and payments, add a `@KafkaListener` on their command topic. It calls the existing `handle(...)` method and publishes the reply. The REST controllers can stay or go.
4. Select the transport with a property and remove `HttpSagaTransport` from the wiring. `OrderSaga` and the handlers stay unchanged.
5. Add a transactional outbox in each service so a state change and the message it publishes commit together.

Why this works: `OrderSaga.onReply` is the only way the saga advances and ignores replies that do not match the order's status, so late or duplicate replies are safe. The order row holds all saga state, including what is needed to send the next command.
