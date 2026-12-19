package com.smartmed.engine.os.events;

/** Persistent processing status of an event. */
public enum EventStatus {
    QUEUED, PROCESSING, COMPLETED, FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
