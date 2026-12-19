package com.smartmed.engine.os.events;

public class TransientStockException extends StockOperationException {
    public TransientStockException(String message, Throwable cause) {
        super("TRANSIENT_FAILURE", message, true, cause);
    }

    protected TransientStockException(String code, String message) {
        super(code, message, true, null);
    }
}
