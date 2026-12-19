package com.smartmed.engine.os.events;

public interface StockLedger {
    LedgerResult apply(StockEvent event);
}
