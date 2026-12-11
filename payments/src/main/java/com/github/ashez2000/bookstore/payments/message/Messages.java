package com.github.ashez2000.bookstore.payments.message;

import java.math.BigDecimal;

/**
 * Saga command handled by payments, and the replies it returns.
 * Plain data so the same handler can be driven by REST today and Kafka later.
 * The order id is the saga id.
 */
public interface Messages {

    record ProcessPayment(Long orderId, BigDecimal amount, String pin) {
    }

    sealed interface Reply permits PaymentDone, PaymentFailed {
    }

    record PaymentDone(Long orderId) implements Reply {
    }

    record PaymentFailed(Long orderId, String reason) implements Reply {
    }
}
