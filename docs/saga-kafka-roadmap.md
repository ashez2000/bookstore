# Kafka Saga Roadmap

Rewrite the order saga on Kafka and delete the synchronous HTTP saga. This supersedes objective 2 in `docs/roadmap.md`.

Each task below is one commit. Do them in order. A task is done when its "Done when" line holds and the build is green. Tests are part of each task, not deferred.

## Progress

Update the checkbox when a task's commit lands. `[~]` means deferred.

- [ ] K1. Kafka in docker compose and test infrastructure
- [ ] K2. Message contract: envelope, topics, schemas
- [ ] K3. Shared `messaging` module: outbox and inbox
- [ ] K4. Books: Kafka participant
- [ ] K5. Payments: Kafka participant, refund, tombstone
- [ ] K6. Orders: new schema and state machine
- [ ] K7. Orders: Kafka orchestrator
- [ ] K8. Retries and dead letter topics
- [ ] K9. Timeouts and recovery
- [ ] K10. Remove the synchronous saga
- [ ] K11. Observability
- [ ] K12. Docs and end-to-end tests

## Problems this fixes

Found in the current synchronous saga.

| # | Problem | Fix |
|---|---------|-----|
| P1 | A crash mid-saga leaves the order in `PENDING`, `RESERVED` or `PAID` forever. Nothing resumes it. | Per-step deadlines and a recovery job (K9). Saga state and the next command are committed together (K3, K7). |
| P2 | If payments succeeds but the reply is lost, the saga treats it as `PaymentFailed`, releases stock, and the customer may be charged for a cancelled order. | An unknown outcome is never a failure. The command is resent and the participant replays its stored outcome (K5, K9). |
| P3 | `ConfirmFailed` leaves the order `PAID` with no refund. | `RefundPayment` compensation (K5, K7). |
| P4 | `ReleaseFailed` leaves stock held until someone retries by hand. | Release is retried until it succeeds, then escalated (K8, K9). |
| P5 | State change and command send are two separate steps. A crash between them loses the command. | Transactional outbox (K3). |
| P6 | Idempotency is per participant and ad hoc. | One inbox table and one rule everywhere (K3). |
| P7 | `POST /orders` blocks on every HTTP hop. | Orders returns `202` with status `PENDING` and the client polls (K7). |
| P8 | Poison messages have nowhere to go. | Retry topics and DLT (K8). |

## Target design

Orchestration is kept. `orders` is the orchestrator, `books` and `payments` are participants. The order id is the saga id.

```
 orders (orchestrator)                    books / payments (participants)
 ┌──────────────────────┐                 ┌──────────────────────────┐
 │ tx: update order     │                 │ tx: inbox insert         │
 │     insert outbox ───┼─ relay ─▶ Kafka ─▶     business change     │
 └──────────────────────┘                 │     insert outbox reply  │
            ▲                             └────────────┬─────────────┘
            │            Kafka ◀── relay ──────────────┘
            └─ inbox insert + onReply (one tx)
```

Every service follows the same two rules:

1. **Send side (outbox).** A state change and the message it causes are written in one database transaction. A relay publishes outbox rows to Kafka afterwards. Delivery is at least once.
2. **Receive side (inbox).** The consumer inserts the message id into an inbox table in the same transaction as the business change. A duplicate hits the primary key and is skipped. Offsets are committed after the transaction, so a crash re-delivers and the inbox absorbs it.

At-least-once delivery plus the inbox gives effectively-once processing.

### Decisions

Change them if you disagree.

- **Orchestration, not choreography.** The state machine stays in one place, which makes timeouts and compensation easier to reason about.
- **Polling outbox relay, not Debezium.** A scheduled relay with `SELECT ... FOR UPDATE SKIP LOCKED` has no extra infrastructure. Debezium CDC is a later upgrade because the outbox table shape stays the same.
- **Message key is the order id.** All messages of one saga land on one partition, so they stay in order.
- **JSON with an envelope**, not Avro. No schema registry for a toy project. Contract tests guard the records instead.
- **Shared `messaging` module** for the envelope, outbox, inbox and relay. These are the same in all three services and must not drift. The message records themselves stay per service, copied as today.
- **Kafka in KRaft mode**, one broker in docker compose.
- **Participants keep their databases.** Outbox and inbox tables live in each service's own database, managed by that service's Flyway.
- **Order creation becomes asynchronous.** `POST /orders` returns `202 Accepted` with the order in `PENDING`. `GET /orders/{id}` shows progress.

### Topics

| Topic | Producer | Consumer | Key |
|-------|----------|----------|-----|
| `books.commands` | orders | books | order id |
| `payments.commands` | orders | payments | order id |
| `orders.replies` | books, payments | orders | order id |
| `<topic>.retry-<n>` | error handler | same consumer | order id |
| `<topic>.DLT` | error handler | operator tooling | order id |

Start with 3 partitions per topic and replication factor 1 (single broker). Topic names live in one constants class per service.

### Messages

Every message is wrapped in an envelope, carried as the record value. Kafka headers carry the trace context.

```
messageId   UUID, unique per message, the inbox key
sagaId      order id
type        e.g. ReserveBook
version     integer, starts at 1
occurredAt  timestamp
causationId messageId of the message that caused this one
payload     the record
```

| Command | Target | Replies |
|---------|--------|---------|
| `ReserveBook(orderId, bookId)` | books | `BookReserved(price)`, `ReserveFailed(reason)` |
| `ProcessPayment(orderId, amount, pin)` | payments | `PaymentDone`, `PaymentFailed(reason)` |
| `ConfirmBook(orderId)` | books | `BookConfirmed`, `ConfirmFailed(reason)` |
| `ReleaseBook(orderId)` | books | `BookReleased` |
| `RefundPayment(orderId)` | payments | `PaymentRefunded` |

New compared with today: `RefundPayment` and `PaymentRefunded`. `ReleaseFailed` is removed. Release is a compensation and must eventually succeed, so a failure is retried (K8) and escalated (K9), not reported as a reply.

A *business* failure (out of stock, bad pin) is a reply. A *technical* failure (database down, bug) is an exception, which goes to the retry and DLT path. The two are never mixed. This is what fixes P2.

### Order state machine

```
PENDING ──BookReserved──▶ RESERVED ──PaymentDone──▶ PAID ──BookConfirmed──▶ CONFIRMED
   │                          │                       │
   │ ReserveFailed            │ PaymentFailed         │ ConfirmFailed
   ▼                          ▼                       ▼
CANCELLED ◀─BookReleased─ CANCELLING            REFUNDING ──PaymentRefunded──▶ CANCELLING
                                                                                   │
                                                          (retries exhausted)      ▼
                                                  any non-terminal ──▶ NEEDS_ATTENTION
```

| Status | Meaning | Terminal |
|--------|---------|----------|
| `PENDING` | `ReserveBook` sent | no |
| `RESERVED` | stock held, `ProcessPayment` sent | no |
| `PAID` | payment taken, `ConfirmBook` sent | no |
| `CONFIRMED` | done | yes |
| `REFUNDING` | confirm failed, `RefundPayment` sent | no |
| `CANCELLING` | compensating, `ReleaseBook` sent | no |
| `CANCELLED` | compensated, failure reason stored | yes |
| `NEEDS_ATTENTION` | automatic recovery gave up | yes, until an operator acts |

Changes from today: `CANCELLING` replaces the "stay `RESERVED` until released" trick, and `REFUNDING` and `NEEDS_ATTENTION` are new. A reply that does not match the current status is ignored, as today.

### Failure handling

| Situation | Behavior |
|-----------|----------|
| Duplicate message | Inbox primary key rejects it. The transaction is a no-op. |
| Reply arrives out of order or late | Status check ignores it. |
| Participant crashes before replying | The command is redelivered. Business handlers are also idempotent per order id, so the outcome is replayed. |
| Reply lost or participant slow | Step deadline passes, recovery job resends the command (K9). |
| Poison message (bad JSON, unknown type) | Skips retries, goes straight to the DLT. |
| Technical error in a handler | Retried with backoff, then goes to the DLT. |
| Payment taken but order is cancelled | `RefundPayment`. Payments also stores a tombstone, so a late `ProcessPayment` after a refund is refused. |
| Retries exhausted | Order moves to `NEEDS_ATTENTION` and an alert metric fires. |

## Tasks

### K1. Kafka in docker compose and test infrastructure

- Add a `kafka` service (`apache/kafka`, KRaft, single broker) with a healthcheck. Expose `9092` for the host.
- Optionally add Kafka UI for development.
- Add `spring-boot-starter-kafka` (Spring Boot 4 name, verify) to the root dependency management. Add Testcontainers (`postgresql`, `kafka`) as test dependencies.
- Add `KAFKA_BOOTSTRAP_SERVERS` to each service's `application.yml`, with a localhost default. Update `start.sh` to wait for Kafka.

Done when `docker compose up` starts a healthy broker and a Testcontainers smoke test produces and consumes one record.

### K2. Message contract: envelope, topics, schemas

- Define the envelope, topic constants and the five commands and eight replies above (`ReleaseFailed` omitted, `PaymentRefunded` added).
- Define JSON serialization: type id in the envelope, not a Java class name in a header, so services stay decoupled. Unknown fields are ignored. Unknown `type` goes to the DLT.
- Add contract tests: the same JSON fixture file is deserialized by each service that uses the record.

Done when every message round-trips through JSON in tests and the fixtures are shared by all three services.

### K3. Shared `messaging` module: outbox and inbox

New maven module `messaging`, a dependency of all three services. It contains no business logic.

**Outbox.**
- Table `outbox`: `id UUID PK`, `topic`, `message_key`, `payload JSONB`, `headers JSONB`, `created_at`, `published_at NULL`, `attempts`.
- `OutboxWriter.write(topic, key, message)` runs inside the caller's transaction. It fails if no transaction is active.
- `OutboxRelay`, scheduled every few hundred ms: select unpublished rows in id order with `FOR UPDATE SKIP LOCKED`, publish with `acks=all` and idempotent producer, wait for the ack, set `published_at`. Order per key is kept by publishing one key's rows sequentially.
- A cleanup job deletes published rows older than a configured age.

**Inbox.**
- Table `inbox`: `message_id UUID PK`, `consumer VARCHAR`, `received_at`.
- `InboxGuard.firstTime(messageId, consumer)` does `INSERT ... ON CONFLICT DO NOTHING` and returns whether a row was inserted.
- A base consumer wrapper runs: begin transaction, inbox check, handler, commit. Offsets use manual ack after commit.

Flyway migrations for both tables ship with the module and each service includes them.

Done when integration tests show (a) a rolled-back transaction publishes nothing, (b) a crash after commit and before publish still delivers, (c) a message delivered twice runs its handler once.

### K4. Books: Kafka participant

- Consume `books.commands`. Route `ReserveBook`, `ConfirmBook`, `ReleaseBook` to the existing `ReservationService` logic.
- Each handler runs in the inbox transaction and writes its reply to the outbox in the same transaction.
- Keep the existing per-order idempotency in `ReservationService`. It stays as a second line of defense, and it covers a resent command that has a new `messageId`.
- Remove `IllegalStateException` for "already confirmed" and "was released" on the confirm and release paths. These become explicit replies where they are business outcomes (`ConfirmFailed`), and release of a confirmed reservation is treated as a no-op that logs an error.
- `ReleaseBook` always replies `BookReleased`.

Done when tests cover each command, duplicate delivery, and a resent command with a new `messageId` returning the same outcome.

### K5. Payments: Kafka participant, refund, tombstone

- Consume `payments.commands`: `ProcessPayment`, `RefundPayment`.
- Add `REFUNDED` to `PaymentStatus` and a migration. `RefundPayment` on a `SUCCESS` payment sets `REFUNDED`. On a missing payment it inserts a `CANCELLED` tombstone row, so a late `ProcessPayment` for that order replies `PaymentFailed("Order cancelled")` instead of charging. Either way it replies `PaymentRefunded`.
- Keep first-outcome-wins idempotency for `ProcessPayment`.
- Outbox for replies, inbox for commands, same as K4.

Done when tests cover refund after success, refund before payment (tombstone), and payment after refund.

### K6. Orders: new schema and state machine

- Migration: add the new statuses, `saga_deadline TIMESTAMP`, `saga_attempts INT`, and `version BIGINT` for optimistic locking. Add the shared outbox and inbox tables.
- Add `@Version` to `Order`. Two replies racing on one order fail one of them, which retries and then sees the new status.
- Rewrite the saga as a pure function: `(order, reply) -> (new status, next command or none)`. This is the single place where transitions live and is unit-testable with no Spring context.
- Existing rows in non-terminal states are moved to `NEEDS_ATTENTION` by the migration.

Done when the transition table above is covered by a unit test, including every ignored out-of-state reply.

### K7. Orders: Kafka orchestrator

- `POST /orders` in one transaction: insert the order as `PENDING`, set the deadline, write `ReserveBook` to the outbox. Return `202` with the order.
- Consume `orders.replies`. For each reply: inbox check, load order, apply the K6 transition, save, write the next command to the outbox. All in one transaction.
- Order creation can accept an optional `Idempotency-Key` header, stored on the order with a unique index, so a client retry does not create a second order.
- The client polls `GET /orders/{id}`.

Done when an end-to-end test (Testcontainers) drives the happy path and each failure path above to the expected terminal status.

### K8. Retries and dead letter topics

- Consumer error handling in each service: non-blocking retries with exponential backoff (for example 1s, 5s, 30s, via `@RetryableTopic` or the retry topic support in Spring Kafka), then `<topic>.DLT`.
- Classify exceptions. Non-retryable (go straight to the DLT): deserialization errors, unknown message type, validation errors. Retryable: everything else, such as database or Kafka outages.
- DLT records keep the original headers plus the exception class, message and stack trace.
- Add a small DLT consumer that logs, counts and persists a `dead_letter` row. Add an admin endpoint to replay one DLT record back to its original topic, guarded the same way as other admin endpoints once auth lands.
- Poison messages must not block the partition.

Done when tests show a transient failure succeeds on retry, a poison message reaches the DLT without blocking later messages on the same partition, and a replay works.

### K9. Timeouts and recovery

- Every non-terminal status has a deadline, set when the command is written (for example 30s, configurable per step).
- `SagaRecovery`, scheduled: find orders whose deadline has passed. In one transaction, increment `saga_attempts`, extend the deadline with backoff, and re-write the command for the current status (`PENDING` resends `ReserveBook`, `RESERVED` resends `ProcessPayment`, `PAID` resends `ConfirmBook`, `REFUNDING` resends `RefundPayment`, `CANCELLING` resends `ReleaseBook`).
- Resends are safe because participants are idempotent per order id (K4, K5).
- After the maximum attempts, move the order to `NEEDS_ATTENTION` and emit a metric.
- A step that never got an answer is **not** a failure. In particular, a `RESERVED` order with a timed-out payment is resent, not cancelled. Cancelling in that state is the P2 bug.
- Use `FOR UPDATE SKIP LOCKED` so several orders instances do not recover the same row.
- Add an admin endpoint to retry a `NEEDS_ATTENTION` order from its last step.

Done when a test that kills the participant mid-saga and restarts it ends in the correct terminal status with exactly one charge and one stock decrement.

### K10. Remove the synchronous saga

Delete the following. Build and tests must still pass.

- `orders`: `saga/transport/` (`SagaTransport`, `HttpSagaTransport`, `ReplyListener`), `client/BooksClient`, `client/PaymentsClient`, `HttpSagaTransportTest`, the `books.url` and `payments.url` settings, and the `spring-boot-starter-restclient` dependency if nothing else uses it.
- `books`: the HTTP command endpoints in `ReservationController` and their error mapping.
- `payments`: the HTTP command endpoint in `PaymentController`. Keep read-only `GET` endpoints.
- `start.sh` and compose: remove `BOOKS_URL` and `PAYMENTS_URL`.
- Replace `OrderService.createOrder` sync wait-and-reread with the K7 flow.

Done when `grep -ri "HttpSagaTransport\|BooksClient\|PaymentsClient"` returns nothing and no service-to-service HTTP calls remain.

### K11. Observability

Build on `docs/observability-roadmap.md`.

- Propagate trace context through Kafka headers, so one order is one trace across all three services, including the outbox hop (store the context in the outbox `headers` column).
- Metrics: `outbox.pending` gauge and oldest-unpublished age, `inbox.duplicates` counter, `saga.duration` timer by final status, `saga.step.attempts` counter, `dlt.records` counter, `orders.needs_attention` gauge.
- Log every transition with the order id, old status, new status and message id.
- Alert suggestions: oldest outbox row older than 30s, any `NEEDS_ATTENTION` order, any DLT record.

Done when one order produces one trace in Zipkin with spans in every service, and the metrics above are visible at `/actuator/metrics`.

### K12. Docs and end-to-end tests

- Update the root README and each service README: new flow, topics, state machine, how to run and how to replay a DLT record.
- Add a failure-injection test suite: kill a participant mid-saga, drop a reply, duplicate every message, and delay messages out of order. Each ends in a correct terminal status.
- Mark objective 2 of `docs/roadmap.md` as superseded by this document.

Done when the README matches the code and the failure-injection suite passes in CI.

## Out of scope

- Debezium or another CDC relay instead of the polling relay.
- Avro, Protobuf or a schema registry.
- Multiple brokers, replication and Kafka security (TLS, SASL).
- Multiple books per order.
- Real payment provider integration.
- Auth on admin endpoints. Use the same approach as `docs/auth-roadmap.md` when it lands.

## Open questions

- Should the client get a webhook or server-sent events when the order reaches a terminal status, or is polling enough?
- Should `NEEDS_ATTENTION` orders retry automatically after a long delay, or only on an operator action?
- Deadline and retry values in K8 and K9 are placeholders. Tune them once there are real timings.
