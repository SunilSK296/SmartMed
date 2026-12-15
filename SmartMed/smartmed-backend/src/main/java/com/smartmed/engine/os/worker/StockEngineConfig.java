package com.smartmed.engine.os.worker;

/**
 * Tunables of the concurrency engine.
 *
 * @param workers          number of worker threads (consumers)
 * @param queueCapacity    bounded queue size (back-pressure threshold)
 * @param maxAttempts      attempts per event for retryable failures
 * @param lockTimeoutMs    max wait for a per-medicine lock
 * @param retryBaseDelayMs first retry delay; doubled per attempt (capped at 5 s)
 */
public record StockEngineConfig(int workers, int queueCapacity, int maxAttempts, long lockTimeoutMs,
                                long retryBaseDelayMs) {

    public static StockEngineConfig defaults() {
        return new StockEngineConfig(8, 10_000, 4, 5_000, 100);
    }

    public StockEngineConfig {
        if (workers <= 0 || queueCapacity <= 0 || maxAttempts <= 0 || lockTimeoutMs <= 0 || retryBaseDelayMs < 0) {
            throw new IllegalArgumentException("invalid engine configuration");
        }
    }
}
