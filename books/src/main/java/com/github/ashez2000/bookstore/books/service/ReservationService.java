package com.github.ashez2000.bookstore.books.service;

import com.github.ashez2000.bookstore.books.entity.Reservation;
import com.github.ashez2000.bookstore.books.entity.ReservationStatus;
import com.github.ashez2000.bookstore.books.message.Messages.*;
import com.github.ashez2000.bookstore.books.repository.BookRepository;
import com.github.ashez2000.bookstore.books.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saga participant. Every handler is idempotent per order id, so a command
 * can be delivered more than once.
 */
@Service
@RequiredArgsConstructor
public class ReservationService {

    private final ReservationRepository reservationRepository;
    private final BookRepository bookRepository;

    @Transactional
    public Reply handle(ReserveBook cmd) {
        var existing = reservationRepository.findByOrderId(cmd.orderId());
        if (existing.isPresent()) {
            // Duplicate command: repeat the original answer.
            if (existing.get().getStatus() == ReservationStatus.RELEASED) {
                return new ReserveFailed(cmd.orderId(), "Reservation was already released");
            }
            var reserved = bookRepository.findById(existing.get().getBookId()).orElseThrow();
            return new BookReserved(cmd.orderId(), reserved.getPrice());
        }

        var book = bookRepository.findByIdForUpdate(cmd.bookId()).orElse(null);
        if (book == null) {
            return new ReserveFailed(cmd.orderId(), "Book not found: " + cmd.bookId());
        }
        if (book.getStock() <= 0) {
            return new ReserveFailed(cmd.orderId(), "Book is out of stock: " + cmd.bookId());
        }

        book.decrementStock();
        bookRepository.save(book);
        reservationRepository.save(new Reservation(cmd.orderId(), cmd.bookId()));
        return new BookReserved(cmd.orderId(), book.getPrice());
    }

    @Transactional
    public Reply handle(ConfirmBook cmd) {
        var reservation = reservationRepository.findByOrderId(cmd.orderId())
                .orElseThrow(() -> new IllegalStateException("No reservation for order " + cmd.orderId()));
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            throw new IllegalStateException("Reservation for order " + cmd.orderId() + " was released");
        }
        reservation.confirm();
        reservationRepository.save(reservation);
        return new BookConfirmed(cmd.orderId());
    }

    @Transactional
    public Reply handle(ReleaseBook cmd) {
        var reservation = reservationRepository.findByOrderId(cmd.orderId()).orElse(null);
        // Nothing reserved, or already released: nothing to undo.
        if (reservation == null || reservation.getStatus() == ReservationStatus.RELEASED) {
            return new BookReleased(cmd.orderId());
        }
        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            throw new IllegalStateException("Reservation for order " + cmd.orderId() + " is already confirmed");
        }

        var book = bookRepository.findByIdForUpdate(reservation.getBookId()).orElseThrow();
        book.incrementStock();
        bookRepository.save(book);
        reservation.release();
        reservationRepository.save(reservation);
        return new BookReleased(cmd.orderId());
    }
}
