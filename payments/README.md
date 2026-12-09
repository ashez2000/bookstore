# BookStore (payments service)

Toy payment processing. Port 8082, database `payments`.

### Endpoints
- POST /api/payments `{orderId, amount, pin}`: returns `PaymentDone`, or 402 `PaymentFailed` when the pin is wrong. The only valid pin is `2222-2222-2222-2222`.
- GET /api/payments/{orderId} (404 when missing)

The first outcome for an order id is stored and returned for every repeat, so the command is idempotent.

### Build Docker Image
```bash
mvn compile jib:dockerBuild
```
