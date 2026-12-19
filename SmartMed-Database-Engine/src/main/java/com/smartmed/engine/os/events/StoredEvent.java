package com.smartmed.engine.os.events;

/** Persistent view of an event. {@code retryableFailure} FAILED events may be re-submitted. */
public record StoredEvent(String eventId, EventStatus status, EventResult result, boolean retryableFailure,
                          int attempts) {
}
