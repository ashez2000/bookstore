# BookStore (orders service)

Orders and the order saga orchestrator. Port 8081, database `orders`.

### Endpoints
- GET /api/orders
- GET /api/orders/{id} (404 when missing)
- POST /api/orders `{bookId, pin}`: creates the order, runs the saga, returns 201 with the order in its final status.

Order status: `PENDING`, `RESERVED`, `PAID`, `CONFIRMED`, `CANCELLED`. A cancelled order has a `failureReason`.

### Configuration
- `BOOKS_URL` (default `http://localhost:8080`)
- `PAYMENTS_URL` (default `http://localhost:8082`)
- `http.connect-timeout` and `http.read-timeout` in `application.yml`

### Code layout
- `saga/OrderSaga`: the state machine. `onReply(reply)` is its only entry point.
- `saga/Messages`: commands and replies.
- `saga/SagaTransport`: how commands are delivered. `HttpSagaTransport` is the synchronous implementation.

### Build Docker Image
```bash
mvn compile jib:dockerBuild
```
