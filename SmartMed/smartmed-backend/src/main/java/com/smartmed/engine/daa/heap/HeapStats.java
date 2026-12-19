package com.smartmed.engine.daa.heap;

/** Operation counters collected by the heap; used to demonstrate the O(log n) behaviour. */
public record HeapStats(long comparisons, long swaps, long inserts, long extracts, long updates, long deletes) {
}
