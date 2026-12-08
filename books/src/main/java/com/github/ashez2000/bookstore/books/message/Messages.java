package com.github.ashez2000.bookstore.books.message;

import java.math.BigDecimal;

/**
 * Saga commands handled by books, and the replies it returns.
 * Plain data so the same handlers can be driven by REST today and Kafka later.
 * The order id is the saga id.
 */
public interface Messages {

    record ReserveBook(Long orderId, Long bookId) {
    }

    record ConfirmBook(Long orderId) {
    }

    record ReleaseBook(Long orderId) {
    }

    sealed interface Reply permits BookReserved, ReserveFailed, BookConfirmed, BookReleased {
    }

    record BookReserved(Long orderId, BigDecimal price) implements Reply {
    }

    record ReserveFailed(Long orderId, String reason) implements Reply {
    }

    record BookConfirmed(Long orderId) implements Reply {
    }

    record BookReleased(Long orderId) implements Reply {
    }
}
