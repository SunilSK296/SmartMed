package com.smartmed.engine.database.transaction;

import com.smartmed.engine.os.events.TransientStockException;

public class InjectedFailureException extends TransientStockException {
    public InjectedFailureException(String message) {
        super(message, (Throwable) null);
    }
}
