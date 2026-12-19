package com.smartmed.engine.os.events;

/** Temporary infrastructure failure (database unavailable, lock timeout). Retried with back-off. */
public class TransientStockException extends StockOperationException {
    public TransientStockException(String message, Throwable cause) {
        super("TRANSIENT_FAILURE", message, true, cause);
    }

    protected TransientStockException(String code, String message) {
        super(code, message, true, null);
    }
}
