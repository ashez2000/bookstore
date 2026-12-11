package com.github.ashez2000.bookstore.orders.saga.transport;

import com.github.ashez2000.bookstore.orders.saga.message.Messages.*;
import com.github.ashez2000.bookstore.orders.client.BooksClient;
import com.github.ashez2000.bookstore.orders.client.PaymentsClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Synchronous transport: each command becomes one HTTP call, and the HTTP
 * result is turned into a reply that is handed straight to the listener.
 * Business failures (409, 402) and outages both become "failed" replies,
 * so the saga never sees an exception.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class HttpSagaTransport implements SagaTransport {

    static final String UNAVAILABLE = "service unavailable";

    private final BooksClient books;
    private final PaymentsClient payments;
    // Lazy lookup: the saga depends on this transport, and this transport calls the saga back.
    private final ObjectProvider<ReplyListener> listener;

    @Override
    public void send(Command command) {
        listener.getObject().onReply(call(command));
    }

    private Reply call(Command command) {
        try {
            return switch (command) {
                case ReserveBook c -> books.reserve(c);
                case ProcessPayment c -> payments.pay(c);
                case ConfirmBook c -> books.confirm(c.orderId());
                case ReleaseBook c -> books.release(c.orderId());
            };
        } catch (RestClientResponseException e) {
            var status = e.getStatusCode().value();
            log.warn("{} failed with HTTP {}", command, status);
            return failed(command, reason(command, e));
        } catch (RestClientException e) {
            log.warn("{} failed: {}", command, e.getMessage());
            return failed(command, UNAVAILABLE);
        }
    }

    /** Business failures carry their reason in the body. Anything else is an outage. */
    private String reason(Command command, RestClientResponseException e) {
        var status = e.getStatusCode().value();
        try {
            if (command instanceof ReserveBook && status == 409) {
                return e.getResponseBodyAs(ReserveFailed.class).reason();
            }
            if (command instanceof ProcessPayment && status == 402) {
                return e.getResponseBodyAs(PaymentFailed.class).reason();
            }
        } catch (RuntimeException ignored) {
            // Unreadable body: fall through to the generic reason.
        }
        return e.getStatusCode().is5xxServerError() ? UNAVAILABLE : "HTTP " + status;
    }

    private Reply failed(Command command, String reason) {
        return switch (command) {
            case ReserveBook c -> new ReserveFailed(c.orderId(), reason);
            case ProcessPayment c -> new PaymentFailed(c.orderId(), reason);
            case ConfirmBook c -> new ConfirmFailed(c.orderId(), reason);
            case ReleaseBook c -> new ReleaseFailed(c.orderId(), reason);
        };
    }
}
