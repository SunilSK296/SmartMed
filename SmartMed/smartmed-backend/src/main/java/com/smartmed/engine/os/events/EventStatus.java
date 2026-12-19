package com.smartmed.engine.os.events;

public enum EventStatus {
    QUEUED, PROCESSING, COMPLETED, FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
