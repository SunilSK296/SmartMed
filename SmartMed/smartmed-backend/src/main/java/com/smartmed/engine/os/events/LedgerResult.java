package com.smartmed.engine.os.events;

import java.util.List;

public record LedgerResult(List<AllocationLine> allocations, long quantityApplied, long resultingTotal) {
}
