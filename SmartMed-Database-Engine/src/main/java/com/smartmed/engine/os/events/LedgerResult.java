package com.smartmed.engine.os.events;

import java.util.List;

/** What the ledger reports after (idempotently) applying an event. */
public record LedgerResult(List<AllocationLine> allocations, long quantityApplied, long resultingTotal) {
}
