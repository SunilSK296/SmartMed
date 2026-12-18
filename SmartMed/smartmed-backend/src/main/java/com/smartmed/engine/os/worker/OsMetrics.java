package com.smartmed.engine.os.worker;

import com.smartmed.engine.os.events.EventResult;
import java.time.Instant;
import java.util.List;

/** Point-in-time metrics of the concurrency engine (refreshed on every call). */
public record OsMetrics(Instant at, boolean running, int workerCount, int activeWorkers, int queueLength,
                        int queueCapacity, long submitted, long processing, long completed, long failed,
                        long duplicatesRejected, long retried, long recovered, long queueRejected,
                        double avgLatencyMs, double p95LatencyMs, long maxLatencyMs, double throughputPerSec,
                        long lockAcquisitions, long lockContentions, long lockTimeouts, int activeLocks,
                        List<WorkerInfo> workers, List<EventResult> recent,
                        StockEngineConfig.Mode mode, int batchSize, List<PartitionMetrics> partitions,
                        long groupCommits, double avgBatchSize) {

    public OsMetrics(Instant at, boolean running, int workerCount, int activeWorkers, int queueLength,
                     int queueCapacity, long submitted, long processing, long completed, long failed,
                     long duplicatesRejected, long retried, long recovered, long queueRejected,
                     double avgLatencyMs, double p95LatencyMs, long maxLatencyMs, double throughputPerSec,
                     long lockAcquisitions, long lockContentions, long lockTimeouts, int activeLocks,
                     List<WorkerInfo> workers, List<EventResult> recent) {
        this(at, running, workerCount, activeWorkers, queueLength, queueCapacity, submitted, processing,
                completed, failed, duplicatesRejected, retried, recovered, queueRejected, avgLatencyMs,
                p95LatencyMs, maxLatencyMs, throughputPerSec, lockAcquisitions, lockContentions,
                lockTimeouts, activeLocks, workers, recent, StockEngineConfig.Mode.SINGLE_WRITER, 16,
                List.of(), 0, 0.0);
    }
}
