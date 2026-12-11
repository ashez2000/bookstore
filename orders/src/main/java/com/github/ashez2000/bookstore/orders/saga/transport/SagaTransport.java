package com.github.ashez2000.bookstore.orders.saga.transport;

import com.github.ashez2000.bookstore.orders.saga.message.Messages.Command;

/**
 * How the saga delivers a command to a participant. The reply comes back
 * through {@link ReplyListener#onReply}, possibly before {@code send} returns
 * (HTTP) or much later (Kafka).
 */
public interface SagaTransport {

    void send(Command command);
}
