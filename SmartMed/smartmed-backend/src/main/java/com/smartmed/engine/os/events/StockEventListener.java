package com.smartmed.engine.os.events;

/** Observer notified after an event reaches a terminal state. Failures in listeners are isolated. */
public interface StockEventListener {

    void onCompleted(StockEvent event, EventResult result);

    void onFailed(StockEvent event, EventResult result);
}
