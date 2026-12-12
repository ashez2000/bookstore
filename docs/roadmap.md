# Bookstore Roadmap

Toy microservice project, kept minimal. Objectives, in order:

1. Migrate to Spring Boot 4 and PostgreSQL.
2. Implement a synchronous orchestrated order saga in `orders`, shaped so the transport can move to Kafka later without rewriting the saga.

Each task below is one commit. Do them in order. A task is done when its "Done when" line holds and the build is green.

## Progress

Update the checkbox when a task's commit lands. `[~]` means deferred.

- [x] T1. Fix root build and ignore build output (`3511e6e`)
- [x] T2. Make the root pom the parent (`73ad1cc`)
- [x] T3. Upgrade to Spring Boot 4 (`1f3c18d`)
- [x] T4. Add PostgreSQL via docker compose (`a1efaba`)
- [x] T5. Add Flyway to each service (`0ec1a28`)
- [x] T6. Simplify the books schema and seed data (`12ccaf3`)
- [x] T7. Books: command handlers and error mapping (`4a363d8`)
- [x] T8. Payments: command handler and idempotency (`5665cdd`)
- [x] T9. Orders: schema, enum, and saga state (`19b6fb7`)
- [x] T10. Orders: messages, transport, HTTP clients (`330ef0c`)
- [x] T11. Orders: orchestrator (`4ecf59a`)
- [~] T12. Tests (deferred)
- [x] T13. Docs (`72ebae6`)

## Target design

| Service  | Port | Database   | Owns                       |
|----------|------|------------|----------------------------|
| books    | 8080 | `books`    | books (with stock), reservations |
| orders   | 8081 | `orders`   | orders, saga orchestration |
| payments | 8082 | `payments` | payments                   |

One PostgreSQL container (docker compose) hosting three databases, one per service. No gateway, discovery, auth or Kafka for now.

Decisions (change them if you disagree):

- **One book per order.** `quantity` is removed. This matches what books already does (stock always drops by 1).
- **Price comes from books.** The reserve reply returns the price, so orders computes the amount itself and the client no longer sends `totalAmount`.
- **Stock lives on `books`.** The separate `inventory` table is merged into `books` as a `stock` column.
- **Flyway owns the schema.** `ddl-auto: validate`. Seed data moves from `data.sql` into a Flyway migration.
- **Declarative HTTP clients** (`@HttpExchange` + `RestClient`, built into Spring) replace OpenFeign. This removes the Spring Cloud dependency and its Boot version coupling.
- **Root pom is the parent** of all modules (Boot parent, Java version, shared dependencies).

### Saga design (Kafka-ready)

The saga is a state machine that only talks in **commands** and **replies**. It never calls HTTP directly, and participants never know who called them.

```
Orchestrator (orders)                         Participant (books / payments)
   |  send(Command)  ------------------------>  handle(Command) -> Reply
   |  <------------------------ Reply           (idempotent per orderId)
   |  onReply(Reply) advances state
```

Messages (plain records in each service, shared by copy to avoid a shared module):

| Command           | Target   | Reply                                  |
|-------------------|----------|----------------------------------------|
| `ReserveBook`     | books    | `BookReserved(price)` / `ReserveFailed(reason)` |
| `ProcessPayment`  | payments | `PaymentDone` / `PaymentFailed(reason)` |
| `ConfirmBook`     | books    | `BookConfirmed` / `ConfirmFailed(reason)` |
| `ReleaseBook`     | books    | `BookReleased` / `ReleaseFailed(reason)` |

Every message carries `orderId` (the saga id). Participants are idempotent per `orderId`, so at-least-once delivery is safe. No separate `messageId` is used.

Saga steps and order status (stored on the order row, so the saga survives restarts):

```
PENDING -> reserve -> RESERVED -> pay -> PAID -> confirm -> CONFIRMED
                 \-> (fail) CANCELLED
                          RESERVED --pay fails--> release -> CANCELLED
```

Three seams make the Kafka move small:

1. `SagaTransport` interface in orders: `void send(Command)`. The sync implementation calls the HTTP client, converts the HTTP result to a `Reply`, and immediately calls `orchestrator.onReply(reply)`. A Kafka implementation publishes the command and a `@KafkaListener` calls `onReply` later. The orchestrator code does not change.
2. `onReply(Reply)` is the only way the saga advances. It loads the order, applies one transition, persists it, sends the next command. It is safe to call twice with the same reply.
3. Participant logic sits in command handlers (`handle(ReserveBook)` etc.). The REST controller is a thin wrapper today. A Kafka listener wraps the same handler later.

Not built now: outbox table, dead-letter handling, retries. Noted in "Later".

## Known issues this roadmap fixes

- `OrderService` reserves before saving the order, but books needs the order id. (T9)
- Feign clients in orders do not match the books and payments APIs; payments client is never called and points at port 3000. (T9, T10, T11)
- No inventory seed data; `Reservation.expires_at` is non-null but never set. (T6)
- Books returns a generic 500 for out-of-stock and unknown book. (T7)
- Payments is not idempotent per order and has no base path. (T8)
- Root `pom.xml` lists removed modules `auth`, `discovery`, `gateway`. (T1)
- `target/` is not ignored. `spring-kafka` is unused. All services use the db name `books_db`. (T1, T4)
- Order status is a free string; `GET /api/orders/{id}` returns `Optional`; no tests; stale READMEs. (T9, T12, T13)

## Tasks

### Phase 0: Hygiene

**T1. Fix root build and ignore build output**
- Remove `auth`, `discovery`, `gateway` from root `pom.xml`. Add `target/` to `.gitignore`. Remove untracked/committed `target/` if tracked (`git rm -r --cached`).
- Remove unused `spring-kafka` from orders.
- Done when: `mvn -q package` passes from the root on current Boot 3.
- Commit: `Fix root modules, ignore target, drop unused kafka`

**T2. Make the root pom the parent**
- Root pom inherits `spring-boot-starter-parent`, sets `java.version`, and holds shared dependencies (lombok, test). Modules use `<parent>` = root. Remove per-module parent blocks and duplicated plugin config.
- Done when: `mvn -q package` passes and each module pom is shorter.
- Commit: `Use root pom as parent`

### Phase 1: Spring Boot 4

**T3. Upgrade to Spring Boot 4**
- Set the parent version to the latest Boot 4.0.x.
- Use the Boot 4 starter names, for example `spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, and the matching `*-test` starters.
- Fix Jackson 3 package changes (`tools.jackson`) and any removed or moved classes. Compile errors point to them.
- Still on H2 and still on OpenFeign only if it compiles on Boot 4; if it blocks, defer to T9, where it is replaced anyway.
- Done when: all three services build and start on Boot 4.
- Commit: `Upgrade to Spring Boot 4`

### Phase 2: PostgreSQL and schema

**T4. Add PostgreSQL via docker compose**
- Add `docker-compose.yml` at the root with a `postgres` service and an init script creating databases `books`, `orders`, `payments`. Credentials come from env with dev defaults.
- Each service: replace H2 with the `postgresql` driver, set datasource url `jdbc:postgresql://localhost:5432/<db>`, remove H2 console config.
- Done when: `docker compose up -d` and all three services start against Postgres (still `ddl-auto: update` for this step).
- Commit: `Switch to PostgreSQL`

**T5. Add Flyway to each service**
- Add `spring-boot-starter-flyway` and `flyway-database-postgresql`. Create `V1__init.sql` for the current schema of each service. Set `ddl-auto: validate`.
- Done when: services start on an empty database and Flyway creates the tables.
- Commit: `Manage schema with Flyway`

**T6. Simplify the books schema and seed data**
- New migration `V2`: add `books.stock`, drop `inventory` and `reservations.expires_at`. Move book and stock seed rows from `data.sql` into a migration. Delete `data.sql`.
- Delete the `Inventory` entity and repository. Stock decrement/increment and the pessimistic lock query move to `BookRepository` / `Book`.
- Remove the old optimistic-lock `reserve/release/updateStock` code in `BookService`.
- Done when: books starts, `GET /api/books` shows stock, `ReservationService` still compiles and reserves against `books.stock`.
- Commit: `Merge inventory into books, seed via Flyway`

### Phase 3: Participants (command handlers)

**T7. Books: command handlers and error mapping**
- Create command and reply records: `ReserveBook(orderId, bookId)`, `ConfirmBook(orderId)`, `ReleaseBook(orderId)`, with replies from the table above. `BookReserved` carries `price`.
- `ReservationService` gets `handle(ReserveBook)`, `handle(ConfirmBook)`, `handle(ReleaseBook)` returning replies. Out of stock and unknown book return `ReserveFailed(reason)` instead of throwing.
- Controller: `POST /api/reservations` (reserve), `POST /api/reservations/{orderId}/confirm`, `POST /api/reservations/{orderId}/release`. Remove `/api/books/{id}/reserve`. Reserve failure returns 409 with the reply body.
- Done when: curl shows reserve decrements stock, a repeat reserve is a no-op, release restores stock once, out of stock gives 409.
- Commit: `Books: reservation command handlers`

**T8. Payments: command handler and idempotency**
- Add `ProcessPayment(orderId, amount, pin)`, replies `PaymentDone` / `PaymentFailed(reason)`. Add `amount` and `status` to the payments table (migration).
- Return the existing result when the same `orderId` is processed twice.
- Controller base path `/api/payments`, `POST /api/payments`. Failure returns 402 with the reply body.
- Done when: curl shows the good pin succeeds, a second call returns the same result without a second row, a bad pin returns 402.
- Commit: `Payments: command handler, idempotent per order`

### Phase 4: Saga in orders

**T9. Orders: schema, enum, and saga state**
- Migration: drop `quantity` and `total_amount`; add `amount` (nullable until reserved), `status` as enum-backed string, `failure_reason`.
- `OrderStatus`: `PENDING, RESERVED, PAID, CONFIRMED, CANCELLED`. `POST /api/orders` takes `{bookId, pin}` only. `GET /api/orders/{id}` returns 404 when missing.
- Done when: creating an order stores a `PENDING` row (no saga yet).
- Commit: `Orders: status enum and simplified schema`

**T10. Orders: messages, transport, HTTP clients**
- Add command and reply records (copies of the books/payments ones). Add `SagaTransport { void send(Command) }`.
- Replace OpenFeign with `@HttpExchange` interfaces `BooksClient` and `PaymentsClient`. URLs and timeouts come from `application.yml` (`books.url`, `payments.url`, connect and read timeout). Remove Spring Cloud from the poms.
- Implement `HttpSagaTransport`: maps each command to a client call, maps HTTP 2xx/409/402 to the proper reply, maps connection errors and 5xx to a `*Failed("service unavailable")` reply, then calls `orchestrator.onReply(reply)`.
- Done when: the code compiles and a unit test shows `HttpSagaTransport` maps 200, 409 and a connection error to the right replies.
- Commit: `Orders: saga messages, transport and HTTP clients`

**T11. Orders: orchestrator**
- `OrderSaga.start(order)` sends `ReserveBook`. `OrderSaga.onReply(reply)` applies the transitions in the diagram: `BookReserved` sets `RESERVED` and amount, sends `ProcessPayment`; `PaymentDone` sets `PAID`, sends `ConfirmBook`; `BookConfirmed` sets `CONFIRMED`; `ReserveFailed` sets `CANCELLED`; `PaymentFailed` sets `CANCELLED` and sends `ReleaseBook`; `BookReleased` finishes. Replies that do not match the current status are ignored (idempotent).
- `OrderService.createOrder` saves `PENDING`, calls `saga.start`, returns the order with its final status.
- If a compensation (`ReleaseBook`) fails, log it and leave the order `RESERVED` with `failure_reason` set, so it can be retried later.
- Done when: the four scenarios pass by hand with curl:
  - good pin: order `CONFIRMED`, stock down by 1, reservation `CONFIRMED`.
  - out of stock: order `CANCELLED`, no payment row.
  - bad pin: order `CANCELLED`, stock restored, reservation `RELEASED`.
  - payments stopped: order `CANCELLED`, stock restored.
- Commit: `Orders: synchronous order saga orchestrator`

### Phase 5: Tests and docs

**T12. Tests** (deferred)
- Orders: `OrderSaga` tests with a fake `SagaTransport` that records commands, one test per transition and one for a duplicate reply. `HttpSagaTransport` mapping test (from T10).
- Books: `ReservationService` idempotency (double reserve, double release, out of stock).
- Payments: idempotency and bad pin.
- Use Testcontainers PostgreSQL for the repository-backed tests, or a mocked repository if too heavy for a toy.
- Done when: `mvn test` passes from the root.
- Commit: `Add saga and handler tests`

**T13. Docs**
- Root README: architecture, how to run (`docker compose up -d`, three `mvn spring-boot:run`), a curl walkthrough of the four scenarios.
- Update the per-service READMEs and delete stale endpoint lists. Add a short "Moving to Kafka" section (see below).
- Commit: `Update READMEs`

## Later (not planned)

**Moving the saga to Kafka**
1. Add `KafkaSagaTransport` in orders: `send` publishes the command to `books.commands` or `payments.commands`, keyed by `orderId`.
2. Add `@KafkaListener` in orders on `saga.replies` that calls `OrderSaga.onReply`.
3. In books and payments, add a `@KafkaListener` on their command topic that calls the existing `handle(...)` and publishes the reply. Keep the REST controllers or delete them.
4. Rely on the per-`orderId` idempotency already in place. Add a `messageId` only if a handler ever needs per-message dedupe.
5. Switch the bean with a property (`saga.transport=kafka`). The orchestrator and handlers stay unchanged.
6. Add the transactional outbox in each service so the state change and the published message commit together.

Other ideas: retry job for orders stuck in `RESERVED`, dead-letter topic, gateway/auth. Observability is planned in [observability-roadmap.md](observability-roadmap.md). Each was removed to keep the project small. Reintroduce only when needed.
