package com.smartmed.engine.os.events;

import java.time.LocalDate;

/** Quantity taken from (or added to) one batch by an event - one FEFO allocation record. */
public record AllocationLine(String batchId, String batchNumber, long quantity, LocalDate expiryDate) {
}
