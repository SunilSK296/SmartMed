package com.smartmed.engine.os.worker;

import org.junit.jupiter.api.DisplayName;

@DisplayName("StockEngineTest in LOCK_BASELINE mode")
class StockEngineBaselineTest extends StockEngineTest {
    @Override
    protected StockEngine newEngine(StockEngineConfig cfg) {
        StockEngineConfig baselineCfg = new StockEngineConfig(cfg.workers(), cfg.queueCapacity(), cfg.maxAttempts(),
                cfg.lockTimeoutMs(), cfg.retryBaseDelayMs(), StockEngineConfig.Mode.LOCK_BASELINE, cfg.batchSize());
        return super.newEngine(baselineCfg);
    }
}

