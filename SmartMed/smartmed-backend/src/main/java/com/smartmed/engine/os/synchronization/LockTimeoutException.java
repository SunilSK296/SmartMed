package com.smartmed.engine.os.synchronization;

import com.smartmed.engine.os.events.TransientStockException;

/** The per-medicine lock could not be acquired in time; the event will be retried. */
public class LockTimeoutException extends TransientStockException {
    public LockTimeoutException(String message) {
        super("LOCK_TIMEOUT", message);
    }
}
