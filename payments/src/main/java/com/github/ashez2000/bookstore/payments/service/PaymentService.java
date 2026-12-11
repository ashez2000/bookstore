package com.github.ashez2000.bookstore.payments.service;

import com.github.ashez2000.bookstore.payments.entity.Payment;
import com.github.ashez2000.bookstore.payments.entity.PaymentStatus;
import com.github.ashez2000.bookstore.payments.repository.PaymentRepository;
import com.github.ashez2000.bookstore.payments.message.Messages.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Saga participant. Idempotent per order id: the first outcome is stored
 * and returned for every repeat of the same command.
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

    static final String VALID_PIN = "2222-2222-2222-2222";
    static final String INVALID_PIN = "Invalid card pin";

    private final PaymentRepository paymentRepository;

    @Transactional
    public Reply handle(ProcessPayment cmd) {
        var existing = paymentRepository.findByOrderId(cmd.orderId());
        if (existing.isPresent()) {
            return toReply(existing.get());
        }

        var payment = new Payment();
        payment.setOrderId(cmd.orderId());
        payment.setAmount(cmd.amount());
        payment.setStatus(VALID_PIN.equals(cmd.pin()) ? PaymentStatus.SUCCESS : PaymentStatus.FAILED);
        return toReply(paymentRepository.save(payment));
    }

    public Optional<Payment> getPayment(long orderId) {
        return paymentRepository.findByOrderId(orderId);
    }

    private Reply toReply(Payment payment) {
        return payment.getStatus() == PaymentStatus.SUCCESS
                ? new PaymentDone(payment.getOrderId())
                : new PaymentFailed(payment.getOrderId(), INVALID_PIN);
    }
}
