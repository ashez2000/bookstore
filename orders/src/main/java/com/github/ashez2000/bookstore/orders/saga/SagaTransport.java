package com.github.ashez2000.bookstore.orders.saga;

import com.github.ashez2000.bookstore.orders.saga.Messages.Command;

/**
 * How the saga delivers a command to a participant. The reply comes back
 * through {@link ReplyListener#onReply}, possibly before {@code send} returns
 * (HTTP) or much later (Kafka).
 */
public interface SagaTransport {

    void send(Command command);
}
