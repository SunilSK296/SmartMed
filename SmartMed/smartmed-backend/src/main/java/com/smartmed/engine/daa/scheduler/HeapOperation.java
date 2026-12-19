package com.smartmed.engine.daa.scheduler;

import java.time.Instant;

public record HeapOperation(long seq, Instant at, String type, String taskId, String medicineName,
                            Double priorityBefore, Double priorityAfter, int heapSizeAfter, String detail) {
}
