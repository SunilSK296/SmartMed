package com.smartmed.engine.os.events;

import java.util.List;
import java.util.Optional;

/**
 * Port for durable event status and database-backed idempotency (implemented with MongoDB and a
 * unique index on {@code eventId}). An in-memory queue alone does NOT give exactly-once semantics
 * across restarts; this store plus the ledger's per-event idempotency does.
 */
public interface EventStore {

    /**
     * Atomically registers a new event as QUEUED. Returns {@code created=false} if the event id is
     * already known, except that a FAILED event with a retryable failure is reset to QUEUED
     * ({@code created=true}).
     */
    RegisterResult register(StockEvent event);

    void markProcessing(String eventId, String workerName, int attempt);

    void markRetry(String eventId, int attempt, String error);

    void markCompleted(EventResult result);

    void markFailed(EventResult result, boolean retryable);

    void recordDuplicate(String eventId);

    /** Events left QUEUED or PROCESSING (e.g. by a crash) that must be re-processed on start-up. */
    List<StockEvent> findRecoverable(int limit);

    Optional<StoredEvent> find(String eventId);
}
