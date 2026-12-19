package com.smartmed.engine.os.events;

/** Base class of failures raised while applying a stock event. */
public class StockOperationException extends RuntimeException {

    private final String code;
    private final boolean retryable;

    public StockOperationException(String code, String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.retryable = retryable;
    }

    public String getCode() {
        return code;
    }

    /** True if re-applying the same event later may succeed (infrastructure failure, lock timeout). */
    public boolean isRetryable() {
        return retryable;
    }
}
