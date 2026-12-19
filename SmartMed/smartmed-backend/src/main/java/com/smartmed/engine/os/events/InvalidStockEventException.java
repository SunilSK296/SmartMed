package com.smartmed.engine.os.events;

public class InvalidStockEventException extends StockOperationException {
    public InvalidStockEventException(String message) {
        super("INVALID_EVENT", message, false, null);
    }
}
