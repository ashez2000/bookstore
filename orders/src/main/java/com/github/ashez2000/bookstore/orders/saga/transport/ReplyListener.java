package com.github.ashez2000.bookstore.orders.saga.transport;

import com.github.ashez2000.bookstore.orders.saga.message.Messages.Reply;

/** Receives replies from the transport. Implemented by the order saga. */
public interface ReplyListener {

    void onReply(Reply reply);
}
