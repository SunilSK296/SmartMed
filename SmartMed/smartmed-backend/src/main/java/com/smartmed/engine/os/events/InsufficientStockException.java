package com.smartmed.engine.os.events;

public class InsufficientStockException extends StockOperationException {
    public InsufficientStockException(String message) {
        super("INSUFFICIENT_STOCK", message, false, null);
    }
}
