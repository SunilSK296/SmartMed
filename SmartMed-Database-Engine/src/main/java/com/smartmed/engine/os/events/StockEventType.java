package com.smartmed.engine.os.events;

/** Kinds of stock-changing events accepted by the concurrency engine. */
public enum StockEventType {
    /** Medicine dispensed to a department; allocated FEFO across batches. */
    CONSUMPTION,
    /** Stock received (creates a batch or tops up an existing one). */
    RECEIPT,
    /** Signed correction of one batch. */
    ADJUSTMENT,
    /** Removal of expired / damaged stock from one batch. */
    WRITE_OFF
}
