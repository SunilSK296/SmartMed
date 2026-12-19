package com.smartmed.engine.daa.heap;

public record HeapStats(long comparisons, long swaps, long inserts, long extracts, long updates, long deletes) {
}
