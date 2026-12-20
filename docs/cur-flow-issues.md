I'll start by finding the saga implementation in the workspace.## Flow

`POST /orders` calls `OrderService.createOrder`. It saves the order as `PENDING`, runs the saga synchronously, and returns the order re-read in its final status.

**Pieces**
- `OrderSaga` is the orchestrator. It holds the state machine on the `orders.status` column. It sends commands through `SagaTransport` and handles replies in `onReply`.
- `HttpSagaTransport` turns each command into one HTTP call. It maps the result to a reply and calls `onReply` before `send` returns, so the whole saga runs recursively in one request thread.
- Mapping rules: a 409 from books becomes `ReserveFailed`, and a 402 from payments becomes `PaymentFailed`. Any other 4xx becomes `HTTP <code>`, and a 5xx or connection error becomes "service unavailable".
- Books (`ReservationService`) and payments (`PaymentService`) are participants. Both are idempotent per `orderId`. Their controllers are thin REST wrappers.
- Service-to-service calls use a bearer token from `ServiceTokenProvider` (client credentials against auth, cached until 30 seconds before expiry).

**State transitions**
```
PENDING  --ReserveBook-->  BookReserved   -> RESERVED (amount set), send ProcessPayment
                           ReserveFailed  -> CANCELLED
RESERVED --ProcessPayment-> PaymentDone   -> PAID, send ConfirmBook
                           PaymentFailed  -> stays RESERVED (reason saved), send ReleaseBook
RESERVED --ReleaseBook-->  BookReleased   -> CANCELLED
                           ReleaseFailed  -> stays RESERVED, reason appended
PAID     --ConfirmBook-->  BookConfirmed  -> CONFIRMED
                           ConfirmFailed  -> stays PAID, reason saved
```
Each reply is applied only if the order is in the expected status (`isIn`), so duplicate or late replies are ignored. The saga is deliberately not `@Transactional`. Each step commits before the next HTTP call, so no database transaction stays open during a call.

## What works
- The happy path and both compensation paths (reserve fails, payment fails then release) are covered by the state machine.
- Transport is separate from saga logic. The `Messages` records and the `SagaTransport` interface are free of HTTP, so a Kafka transport can replace the HTTP one (see `docs/saga-kafka-roadmap.md`).
- The status guard makes replies idempotent.
- Participants are idempotent. Books returns the original answer on a repeat reserve, and release and confirm are guarded. Payments stores the first outcome. Books also takes a row lock (`findByIdForUpdate`) when changing stock.
- Failures never reach the saga as exceptions. Outages, timeouts and unreadable bodies all become "failed" replies.
- Migration `V2` backfills old orders to `CANCELLED` and makes `status` non-null.
- Auth is service-to-service with a cached token.

## Issues

**Correctness**
1. **Timeout on reserve leaks stock.** If the books call times out after books has committed the reservation, the transport returns `ReserveFailed` and the order goes `CANCELLED`. No `ReleaseBook` is sent, so the stock stays held forever.
2. **Timeout on payment can take money and release the book.** A timed-out payment becomes `PaymentFailed`, so the saga releases the book. Payments may have actually succeeded. The customer is charged for a cancelled order, and there is no refund command.
3. **Confirm/release 5xx is treated as definitive failure.** Books throws `IllegalStateException` for "no reservation", "released" and "already confirmed". That surfaces as a 500, which the transport reports as "service unavailable". These are permanent errors, but they look transient.
4. **No recovery for stuck orders.** `ConfirmFailed` leaves the order `PAID` and `ReleaseFailed` leaves it `RESERVED`. The code comments say "manual retry", but no retry job, endpoint or scheduler exists. A crash between `save` and `send` leaves an order stuck in `PENDING`, `RESERVED` or `PAID`, because there is no outbox and no startup sweep.
5. **Weak concurrency control on the order row.** The saga does read-modify-write on the order with no `@Version` or lock. This is safe today because each order runs in one thread. It becomes unsafe once replies are asynchronous (Kafka) or retries run in parallel.

**Design and ops**
6. **Synchronous request.** `createOrder` blocks for up to four downstream calls (plus a token fetch). The latency is the sum of the read timeouts in the worst case, and the call stack is nested (`send` → `onReply` → `send`).
7. **Payment PIN stored in plaintext** in `orders.payment_pin` (the migration calls it a toy). It is also sent through the saga messages.
8. **Price drift on a duplicate reserve.** A repeated `ReserveBook` returns the book's current price, not the price at the time of reservation.
9. **Failure reason can be misleading.** The `ReleaseFailed` handler appends to `getFailureReason()`. Within the current paths that value is always set by the earlier `PaymentFailed`, but nothing enforces it, so a null would produce "null; release failed".
10. **Test coverage is thin.** The only saga-related test I found is `HttpSagaTransportTest`. I found no tests for `OrderSaga` transitions or for the participant services. I searched by the word "saga", so tests that don't use it could exist.

## Suggested fix order
1. Send `ReleaseBook` when `ReserveBook` times out. Books release is already idempotent and handles "no reservation".
2. Separate "unknown outcome" (timeout) from "definite failure" in the transport. For payments, query `GET /api/payments/{orderId}` before compensating.
3. Add a scheduled sweeper that retries stuck `PENDING`, `RESERVED` and `PAID` orders. Every command is idempotent, so retrying is safe.
4. Add `OrderSaga` unit tests with a fake transport.

I only read the code and did not run anything. I can implement any of these fixes if you want.