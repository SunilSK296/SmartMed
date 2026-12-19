package com.smartmed.engine.database.transaction;

import com.smartmed.engine.os.events.TransientStockException;

/** Failure deliberately raised by the {@link FailureInjector} to demonstrate rollback (never in normal operation). */
public class InjectedFailureException extends TransientStockException {
    public InjectedFailureException(String message) {
        super(message, (Throwable) null);
    }
}
