package com.smartmed.engine.os.worker;

/**
 * Live metrics of one engine partition.
 *
 * @param partition   partition index (0..N-1)
 * @param queueLength current number of events waiting in the partition's queue
 * @param processed   total events successfully processed by this partition
 * @param failed      total events failed by this partition
 * @param batches     total batches dispatched to this partition
 * @param restarts    number of times this partition thread was restarted by the supervisor
 * @param halted      true if this partition is halted due to repeated crashes
 */
public record PartitionMetrics(int partition, int queueLength, long processed, long failed,
                               long batches, int restarts, boolean halted) {
}

