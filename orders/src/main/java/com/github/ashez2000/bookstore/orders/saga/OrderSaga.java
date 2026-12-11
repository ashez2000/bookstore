package com.github.ashez2000.bookstore.orders.saga;

import com.github.ashez2000.bookstore.orders.entity.Order;
import com.github.ashez2000.bookstore.orders.repository.OrderRepository;
import com.github.ashez2000.bookstore.orders.entity.OrderStatus;
import com.github.ashez2000.bookstore.orders.saga.message.Messages.*;
import com.github.ashez2000.bookstore.orders.saga.transport.ReplyListener;
import com.github.ashez2000.bookstore.orders.saga.transport.SagaTransport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import static com.github.ashez2000.bookstore.orders.entity.OrderStatus.*;

/**
 * Orchestrates the order saga as a state machine kept on the order row.
 * <pre>
 * PENDING --BookReserved--> RESERVED --PaymentDone--> PAID --BookConfirmed--> CONFIRMED
 * PENDING --ReserveFailed--> CANCELLED
 * RESERVED --PaymentFailed--> (ReleaseBook) --BookReleased--> CANCELLED
 * </pre>
 * The saga only sends commands and reacts to replies. It does not know how
 * they travel. {@link #onReply} is the single entry point, and a reply that
 * does not match the order's current status is ignored, so duplicates are safe.
 * <p>
 * Not transactional on purpose: each state change commits before the next
 * command goes out, so no database transaction is held open during HTTP calls.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderSaga implements ReplyListener {

    private final OrderRepository orders;
    private final SagaTransport transport;

    public void start(Order order) {
        transport.send(new ReserveBook(order.getId(), order.getBookId()));
    }

    @Override
    public void onReply(Reply reply) {
        var order = orders.findById(reply.orderId()).orElse(null);
        if (order == null) {
            log.warn("Reply for unknown order: {}", reply);
            return;
        }

        switch (reply) {
            case BookReserved r -> {
                if (!isIn(order, reply, PENDING)) return;
                order.setAmount(r.price());
                save(order, RESERVED, null);
                transport.send(new ProcessPayment(order.getId(), r.price(), order.getPaymentPin()));
            }
            case ReserveFailed r -> {
                if (!isIn(order, reply, PENDING)) return;
                save(order, CANCELLED, r.reason());
            }
            case PaymentDone ignored -> {
                if (!isIn(order, reply, RESERVED)) return;
                save(order, PAID, null);
                transport.send(new ConfirmBook(order.getId()));
            }
            case PaymentFailed r -> {
                if (!isIn(order, reply, RESERVED)) return;
                // Stay RESERVED until the reservation is actually released.
                save(order, RESERVED, r.reason());
                transport.send(new ReleaseBook(order.getId()));
            }
            case BookConfirmed ignored -> {
                if (!isIn(order, reply, PAID)) return;
                save(order, CONFIRMED, null);
            }
            case BookReleased ignored -> {
                if (!isIn(order, reply, RESERVED)) return;
                save(order, CANCELLED, order.getFailureReason());
            }
            case ConfirmFailed r -> {
                // Payment is taken but the reservation is not confirmed. Left PAID for a manual retry.
                log.error("Order {} paid but confirm failed: {}", order.getId(), r.reason());
                if (isIn(order, reply, PAID)) save(order, PAID, "Confirm failed: " + r.reason());
            }
            case ReleaseFailed r -> {
                // Stock is still held. Left RESERVED for a manual retry.
                log.error("Order {} cancelled but release failed: {}", order.getId(), r.reason());
                if (isIn(order, reply, RESERVED)) {
                    save(order, RESERVED, order.getFailureReason() + "; release failed: " + r.reason());
                }
            }
        }
    }

    private boolean isIn(Order order, Reply reply, OrderStatus expected) {
        if (order.getStatus() == expected) {
            return true;
        }
        log.info("Ignoring {} for order {} in status {}", reply, order.getId(), order.getStatus());
        return false;
    }

    private void save(Order order, OrderStatus status, String failureReason) {
        order.setStatus(status);
        order.setFailureReason(failureReason);
        orders.save(order);
    }
}
