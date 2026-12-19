package com.smartmed.engine.os.events;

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

    public boolean isRetryable() {
        return retryable;
    }
}
