package com.smartmed.engine.daa.scheduler;

import java.time.Instant;

/** One entry of the heap operation log (shown in the visualiser). Real operations only. */
public record HeapOperation(long seq, Instant at, String type, String taskId, String medicineName,
                            Double priorityBefore, Double priorityAfter, int heapSizeAfter, String detail) {
}
