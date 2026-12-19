package com.smartmed.restock;

public enum TaskStatus {
    /** Waiting for Inventory Manager approval; present in the max-heap. */
    OPEN,
    APPROVED,
    REJECTED,
    /** A purchase order exists. */
    ORDERED,
    FULFILLED,
    CANCELLED;

    /** True while the task blocks creation of another task for the same medicine. */
    public boolean isActive() {
        return this == OPEN || this == APPROVED || this == ORDERED;
    }
}
