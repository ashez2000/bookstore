# BookStore (books service)

Book catalog, stock and reservations. Port 8080, database `books`.

### Endpoints

Catalog
- GET /api/books
- GET /api/books/{id}
- DELETE /api/books/{id}
- POST /api/books `{isbn, title, description, author, price, currency?, stock?}`: currency defaults to INR and stock to 10. Returns 201, 400 on invalid input, 409 on a duplicate isbn.

Saga commands (called by orders)
- POST /api/reservations `{orderId, bookId}`: reserves one copy. Returns `BookReserved` with the price, or 409 `ReserveFailed` when the book is unknown or out of stock.
- POST /api/reservations/{orderId}/confirm
- POST /api/reservations/{orderId}/release

All three are idempotent per order id. Confirm without a reservation, and release after confirm, return 409.

### Build Docker Image
```bash
mvn compile jib:dockerBuild
```
