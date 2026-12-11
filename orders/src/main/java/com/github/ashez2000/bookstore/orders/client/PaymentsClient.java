package com.github.ashez2000.bookstore.orders.client;

import com.github.ashez2000.bookstore.orders.saga.message.Messages.PaymentDone;
import com.github.ashez2000.bookstore.orders.saga.message.Messages.ProcessPayment;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/api/payments")
public interface PaymentsClient {

    @PostExchange
    PaymentDone pay(@RequestBody ProcessPayment command);
}
