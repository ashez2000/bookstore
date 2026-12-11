package com.github.ashez2000.bookstore.orders.saga.message;

import java.math.BigDecimal;

/**
 * Commands the order saga sends and the replies it receives.
 * Plain data, independent of how they travel (HTTP today, Kafka later).
 * The order id is the saga id. Records mirror the ones in books and payments.
 */
public interface Messages {

    sealed interface Command permits ReserveBook, ProcessPayment, ConfirmBook, ReleaseBook {
        Long orderId();
    }

    record ReserveBook(Long orderId, Long bookId) implements Command {
    }

    record ProcessPayment(Long orderId, BigDecimal amount, String pin) implements Command {
    }

    record ConfirmBook(Long orderId) implements Command {
    }

    record ReleaseBook(Long orderId) implements Command {
    }

    sealed interface Reply permits BookReserved, ReserveFailed, PaymentDone, PaymentFailed,
            BookConfirmed, ConfirmFailed, BookReleased, ReleaseFailed {
        Long orderId();
    }

    record BookReserved(Long orderId, BigDecimal price) implements Reply {
    }

    record ReserveFailed(Long orderId, String reason) implements Reply {
    }

    record PaymentDone(Long orderId) implements Reply {
    }

    record PaymentFailed(Long orderId, String reason) implements Reply {
    }

    record BookConfirmed(Long orderId) implements Reply {
    }

    record ConfirmFailed(Long orderId, String reason) implements Reply {
    }

    record BookReleased(Long orderId) implements Reply {
    }

    record ReleaseFailed(Long orderId, String reason) implements Reply {
    }
}
