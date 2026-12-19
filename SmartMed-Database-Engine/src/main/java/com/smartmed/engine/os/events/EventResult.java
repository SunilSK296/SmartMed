package com.smartmed.engine.os.events;

import java.time.Instant;
import java.util.List;

/** Outcome of processing one event (also what is persisted as the event's result). */
public record EventResult(String eventId, StockEventType type, String medicineId, EventStatus status,
                          long quantityRequested, long quantityApplied, List<AllocationLine> allocations,
                          long resultingTotal, String errorCode, String errorMessage, String workerName,
                          int attempts, long latencyMs, Instant completedAt) {

    public boolean isSuccess() {
        return status == EventStatus.COMPLETED;
    }
}
