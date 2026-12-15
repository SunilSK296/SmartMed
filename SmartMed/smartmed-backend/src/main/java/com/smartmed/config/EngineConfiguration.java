package com.smartmed.config;

import com.smartmed.engine.daa.priority.PriorityCalculator;
import com.smartmed.engine.daa.priority.PriorityWeights;
import com.smartmed.engine.daa.scheduler.RestockPriorityScheduler;
import com.smartmed.engine.database.service.MongoEventStore;
import com.smartmed.engine.database.service.MongoStockLedger;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.engine.os.worker.StockEngineConfig;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;

/** Wires the framework-free engine cores (E1, E2) into Spring. */
@Configuration
public class EngineConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Multi-document transactions (replica set required). Disabled with MONGODB_TRANSACTIONS=false. */
    @Bean
    @ConditionalOnProperty(name = "smartmed.database.transactions", havingValue = "true")
    MongoTransactionManager mongoTransactionManager(MongoDatabaseFactory factory) {
        return new MongoTransactionManager(factory);
    }

    @Bean
    StockEngine stockEngine(MongoStockLedger ledger, MongoEventStore store, AppProperties p, Clock clock) {
        AppProperties.Engine e = p.engine();
        return new StockEngine(ledger, store, new StockEngineConfig(e.workers(), e.queueCapacity(), e.maxAttempts(),
                e.lockTimeoutMs(), e.retryBaseDelayMs()), clock);
    }

    @Bean
    PriorityCalculator priorityCalculator(AppProperties p) {
        AppProperties.Priority.Weights w = p.priority().weights();
        return new PriorityCalculator(new PriorityWeights(w.stock(), w.consumption(), w.criticality(), w.expiry()),
                p.priority().coverHorizonDays());
    }

    @Bean
    RestockPriorityScheduler restockPriorityScheduler(Clock clock) {
        return new RestockPriorityScheduler(clock);
    }
}
