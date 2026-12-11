package com.github.ashez2000.bookstore.orders.saga.transport;

import com.github.ashez2000.bookstore.orders.saga.message.Messages.*;
import com.github.ashez2000.bookstore.orders.client.BooksClient;
import com.github.ashez2000.bookstore.orders.client.HttpClientConfig;
import com.github.ashez2000.bookstore.orders.client.PaymentsClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class HttpSagaTransportTest {

    private MockRestServiceServer booksServer;
    private MockRestServiceServer paymentsServer;
    private final List<Reply> replies = new ArrayList<>();
    private HttpSagaTransport transport;

    @BeforeEach
    void setUp() {
        var booksBuilder = RestClient.builder().baseUrl("http://books");
        var paymentsBuilder = RestClient.builder().baseUrl("http://payments");
        booksServer = MockRestServiceServer.bindTo(booksBuilder).build();
        paymentsServer = MockRestServiceServer.bindTo(paymentsBuilder).build();

        var beanFactory = new DefaultListableBeanFactory();
        ReplyListener listener = replies::add;
        beanFactory.registerSingleton("listener", listener);
        var provider = beanFactory.getBeanProvider(ReplyListener.class);
        transport = new HttpSagaTransport(
                HttpClientConfig.proxy(booksBuilder.build(), BooksClient.class),
                HttpClientConfig.proxy(paymentsBuilder.build(), PaymentsClient.class),
                provider);
    }

    @Test
    void reserveOkBecomesBookReserved() {
        booksServer.expect(requestTo("http://books/api/reservations")).andExpect(method(POST))
                .andRespond(withSuccess("{\"orderId\":1,\"price\":649.00}", MediaType.APPLICATION_JSON));

        transport.send(new ReserveBook(1L, 10L));

        assertThat(replies).containsExactly(new BookReserved(1L, new BigDecimal("649.00")));
    }

    @Test
    void reserveConflictBecomesReserveFailedWithReason() {
        booksServer.expect(requestTo("http://books/api/reservations"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"orderId\":1,\"reason\":\"Book is out of stock: 10\"}"));

        transport.send(new ReserveBook(1L, 10L));

        assertThat(replies).containsExactly(new ReserveFailed(1L, "Book is out of stock: 10"));
    }

    @Test
    void reserveConnectionErrorBecomesReserveFailedUnavailable() {
        booksServer.expect(requestTo("http://books/api/reservations"))
                .andRespond(request -> {
                    throw new IOException("connection refused");
                });

        transport.send(new ReserveBook(1L, 10L));

        assertThat(replies).containsExactly(new ReserveFailed(1L, "service unavailable"));
    }

    @Test
    void paymentOkBecomesPaymentDone() {
        paymentsServer.expect(requestTo("http://payments/api/payments")).andExpect(method(POST))
                .andRespond(withSuccess("{\"orderId\":1}", MediaType.APPLICATION_JSON));

        transport.send(new ProcessPayment(1L, new BigDecimal("649.00"), "2222-2222-2222-2222"));

        assertThat(replies).containsExactly(new PaymentDone(1L));
    }

    @Test
    void paymentRequiredBecomesPaymentFailedWithReason() {
        paymentsServer.expect(requestTo("http://payments/api/payments"))
                .andRespond(withStatus(HttpStatus.PAYMENT_REQUIRED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"orderId\":1,\"reason\":\"Invalid card pin\"}"));

        transport.send(new ProcessPayment(1L, BigDecimal.TEN, "bad"));

        assertThat(replies).containsExactly(new PaymentFailed(1L, "Invalid card pin"));
    }

    @Test
    void confirmAndReleaseOk() {
        booksServer.expect(requestTo("http://books/api/reservations/1/confirm"))
                .andRespond(withSuccess("{\"orderId\":1}", MediaType.APPLICATION_JSON));
        booksServer.expect(requestTo("http://books/api/reservations/1/release"))
                .andRespond(withSuccess("{\"orderId\":1}", MediaType.APPLICATION_JSON));

        transport.send(new ConfirmBook(1L));
        transport.send(new ReleaseBook(1L));

        assertThat(replies).containsExactly(new BookConfirmed(1L), new BookReleased(1L));
    }

    @Test
    void serverErrorOnReleaseBecomesReleaseFailedUnavailable() {
        booksServer.expect(requestTo("http://books/api/reservations/1/release"))
                .andRespond(withServerError());

        transport.send(new ReleaseBook(1L));

        assertThat(replies).containsExactly(new ReleaseFailed(1L, "service unavailable"));
    }

    @Test
    void conflictOnConfirmBecomesConfirmFailed() {
        booksServer.expect(requestTo("http://books/api/reservations/1/confirm"))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        transport.send(new ConfirmBook(1L));

        assertThat(replies).containsExactly(new ConfirmFailed(1L, "HTTP 409"));
    }
}
