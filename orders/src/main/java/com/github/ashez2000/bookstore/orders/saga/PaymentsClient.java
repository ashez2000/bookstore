package com.github.ashez2000.bookstore.orders.saga;

import com.github.ashez2000.bookstore.orders.saga.Messages.PaymentDone;
import com.github.ashez2000.bookstore.orders.saga.Messages.ProcessPayment;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/api/payments")
public interface PaymentsClient {

    @PostExchange
    PaymentDone pay(@RequestBody ProcessPayment command);
}
