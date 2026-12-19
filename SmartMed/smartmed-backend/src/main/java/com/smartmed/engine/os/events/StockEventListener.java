package com.smartmed.engine.os.events;

public interface StockEventListener {
    void onCompleted(StockEvent event, EventResult result);

    void onFailed(StockEvent event, EventResult result);
}
