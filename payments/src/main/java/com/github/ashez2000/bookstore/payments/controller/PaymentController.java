package com.github.ashez2000.bookstore.payments.controller;

import com.github.ashez2000.bookstore.payments.entity.Payment;
import com.github.ashez2000.bookstore.payments.service.PaymentService;
import com.github.ashez2000.bookstore.payments.message.Messages.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Thin REST wrapper over the saga command handler. */
@RestController
@RequestMapping(path = "/api/payments", produces = {MediaType.APPLICATION_JSON_VALUE})
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    ResponseEntity<Reply> processPayment(@RequestBody ProcessPayment command) {
        var reply = paymentService.handle(command);
        var status = reply instanceof PaymentFailed ? HttpStatus.PAYMENT_REQUIRED : HttpStatus.OK;
        return ResponseEntity.status(status).body(reply);
    }

    @GetMapping("/{orderId}")
    ResponseEntity<Payment> getPayment(@PathVariable long orderId) {
        return ResponseEntity.of(paymentService.getPayment(orderId));
    }
}
