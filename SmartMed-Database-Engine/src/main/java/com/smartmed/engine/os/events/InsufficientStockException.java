package com.smartmed.engine.os.events;

/** Not enough unexpired stock to satisfy a consumption. Business failure - never retried. */
public class InsufficientStockException extends StockOperationException {
    public InsufficientStockException(String message) {
        super("INSUFFICIENT_STOCK", message, false, null);
    }
}
