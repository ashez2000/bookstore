package com.github.ashez2000.bookstore.orders.client;

import com.github.ashez2000.bookstore.orders.saga.message.Messages.*;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/api/reservations")
public interface BooksClient {

    @PostExchange
    BookReserved reserve(@RequestBody ReserveBook command);

    @PostExchange("/{orderId}/confirm")
    BookConfirmed confirm(@PathVariable Long orderId);

    @PostExchange("/{orderId}/release")
    BookReleased release(@PathVariable Long orderId);
}
