package com.smartmed.engine.os.events;

public record StoredEvent(String eventId, EventStatus status, EventResult result, boolean retryableFailure,
                          int attempts) {
}
