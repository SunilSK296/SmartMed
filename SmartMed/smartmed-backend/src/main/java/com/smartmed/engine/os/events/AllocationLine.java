package com.smartmed.engine.os.events;

import java.time.LocalDate;

public record AllocationLine(String batchId, String batchNumber, long quantity, LocalDate expiryDate) {
}
