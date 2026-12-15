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
                        List<WorkerInfo> workers, List<EventResult> recent) {
}
