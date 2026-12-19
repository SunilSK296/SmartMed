package com.smartmed.engine.os.events;

import java.util.List;
import java.util.Optional;

public interface EventStore {
    RegisterResult register(StockEvent event);

    void markProcessing(String eventId, String workerName, int attempt);

    void markRetry(String eventId, int attempt, String error);

    void markCompleted(EventResult result);

    void markFailed(EventResult result, boolean retryable);

    void recordDuplicate(String eventId);

    List<StockEvent> findRecoverable(int limit);

    Optional<StoredEvent> find(String eventId);
}
