package com.smartmed.engine.os.worker;

public record StockEngineConfig(int workers, int queueCapacity, int maxAttempts, long lockTimeoutMs,
                                long retryBaseDelayMs, Mode mode, int batchSize) {
    public enum Mode {
        SINGLE_WRITER,
        LOCK_BASELINE
    }

    public static StockEngineConfig defaults() {
        return new StockEngineConfig(8, 10_000, 4, 5_000, 100, Mode.SINGLE_WRITER, 16);
    }

    public StockEngineConfig(int workers, int queueCapacity, int maxAttempts, long lockTimeoutMs,
                            long retryBaseDelayMs) {
        this(workers, queueCapacity, maxAttempts, lockTimeoutMs, retryBaseDelayMs, Mode.SINGLE_WRITER, 16);
    }

    public StockEngineConfig {
        if (workers <= 0 || queueCapacity <= 0 || maxAttempts <= 0 || lockTimeoutMs <= 0 || retryBaseDelayMs < 0 || batchSize <= 0) {
            throw new IllegalArgumentException("invalid engine configuration");
        }
        if (mode == null) {
            mode = Mode.SINGLE_WRITER;
        }
    }
}
