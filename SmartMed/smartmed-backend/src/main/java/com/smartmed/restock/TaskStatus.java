package com.smartmed.restock;

public enum TaskStatus {
    OPEN,
    APPROVED,
    REJECTED,
    ORDERED,
    FULFILLED,
    CANCELLED;

    public boolean isActive() {
        return this == OPEN || this == APPROVED || this == ORDERED;
    }
}
