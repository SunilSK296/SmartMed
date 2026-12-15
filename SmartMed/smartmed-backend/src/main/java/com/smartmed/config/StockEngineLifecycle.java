package com.smartmed.config;

import com.smartmed.engine.os.events.StockEventListener;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.restock.RestockService;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Starts the engines after the application context is ready: rebuilds the heap from persisted tasks (E2),
 * starts the worker pool, registers the post-processing listeners and recovers unfinished events (E1).
 */
@Component
public class StockEngineLifecycle implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(StockEngineLifecycle.class);

    private final StockEngine engine;
    private final RestockService restock;
    private final ObjectProvider<StockEventListener> listeners;
    private volatile boolean running;

    public StockEngineLifecycle(StockEngine engine, RestockService restock, ObjectProvider<StockEventListener> listeners) {
        this.engine = engine;
        this.restock = restock;
        this.listeners = listeners;
    }

    @Override
    public void start() {
        listeners.orderedStream().forEach(engine::addListener);
        try {
            restock.rebuildHeap();
        } catch (RuntimeException e) {
            LOG.error("Could not rebuild the restock heap: {}", e.getMessage());
        }
        engine.start();
        try {
            engine.recover();
        } catch (RuntimeException e) {
            LOG.error("Event recovery failed: {}", e.getMessage());
        }
        running = true;
    }

    @Override
    public void stop() {
        engine.shutdown(5000);
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Start late (after repositories and indexes are ready), stop early. */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 100;
    }
}
