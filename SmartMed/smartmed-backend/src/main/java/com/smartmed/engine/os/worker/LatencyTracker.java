package com.smartmed.engine.os.worker;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

/** Lock-free latency statistics: running average/max plus a ring buffer of the last samples for p95/p99. */
final class LatencyTracker {

    private static final int RING = 4096;

    private final AtomicLongArray ring = new AtomicLongArray(RING);
    private final LongAdder count = new LongAdder();
    private final LongAdder total = new LongAdder();
    private final java.util.concurrent.atomic.AtomicLong max = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong cursor = new java.util.concurrent.atomic.AtomicLong();

    void record(long ms) {
        count.increment();
        total.add(ms);
        max.accumulateAndGet(ms, Math::max);
        ring.set((int) (cursor.getAndIncrement() % RING), ms);
    }

    double average() {
        long c = count.sum();
        return c == 0 ? 0 : (double) total.sum() / c;
    }

    long max() {
        return max.get();
    }

    double p95() {
        long n = Math.min(cursor.get(), RING);
        if (n == 0) {
            return 0;
        }
        long[] copy = new long[(int) n];
        for (int i = 0; i < n; i++) {
            copy[i] = ring.get(i);
        }
        Arrays.sort(copy);
        return copy[(int) Math.min(n - 1, Math.ceil(n * 0.95) - 1)];
    }

    double p99() {
        long n = Math.min(cursor.get(), RING);
        if (n == 0) {
            return 0;
        }
        long[] copy = new long[(int) n];
        for (int i = 0; i < n; i++) {
            copy[i] = ring.get(i);
        }
        Arrays.sort(copy);
        return copy[(int) Math.min(n - 1, Math.ceil(n * 0.99) - 1)];
    }
}
