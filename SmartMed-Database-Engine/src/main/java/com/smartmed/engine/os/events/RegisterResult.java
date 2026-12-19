package com.smartmed.engine.os.events;

/** Result of the atomic "insert if absent" on the event store. */
public record RegisterResult(boolean created, StoredEvent existing) {
}
