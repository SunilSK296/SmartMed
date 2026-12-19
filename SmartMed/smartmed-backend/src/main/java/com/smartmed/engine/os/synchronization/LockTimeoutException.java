package com.smartmed.engine.os.synchronization;

import com.smartmed.engine.os.events.TransientStockException;

public class LockTimeoutException extends TransientStockException {
    public LockTimeoutException(String message) {
        super("LOCK_TIMEOUT", message);
    }
}
