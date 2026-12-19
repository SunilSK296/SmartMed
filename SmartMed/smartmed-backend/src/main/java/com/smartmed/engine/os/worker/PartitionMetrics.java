package com.smartmed.engine.os.worker;

public record PartitionMetrics(int partition, int queueLength, long processed, long failed,
                               long batches, int restarts, boolean halted) {
}

