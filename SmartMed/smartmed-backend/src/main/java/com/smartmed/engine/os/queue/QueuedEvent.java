package com.smartmed.engine.os.queue;

import com.smartmed.engine.os.events.StockEvent;

/** An event waiting in the queue together with its attempt counter and submit timestamp. */
public record QueuedEvent(StockEvent event, int attempt, long submittedNanos) {

    public QueuedEvent nextAttempt() {
        return new QueuedEvent(event, attempt + 1, submittedNanos);
    }
}
