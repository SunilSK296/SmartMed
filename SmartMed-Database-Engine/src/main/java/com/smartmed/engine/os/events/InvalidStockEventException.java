package com.smartmed.engine.os.events;

/** Structurally or semantically invalid event (unknown medicine/batch, bad quantity...). Never retried. */
public class InvalidStockEventException extends StockOperationException {
    public InvalidStockEventException(String message) {
        super("INVALID_EVENT", message, false, null);
    }
}
