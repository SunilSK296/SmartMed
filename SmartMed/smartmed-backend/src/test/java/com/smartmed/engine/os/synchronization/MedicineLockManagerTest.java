package com.smartmed.engine.os.synchronization;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class MedicineLockManagerTest {

    @Test void providesMutualExclusionPerKey() throws Exception {
        MedicineLockManager m = new MedicineLockManager();
        int[] counter = {0};                       // intentionally non-volatile, non-atomic
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger maxInside = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch done = new CountDownLatch(16);
        for (int t = 0; t < 16; t++) {
            pool.submit(() -> {
                for (int i = 0; i < 500; i++) {
                    m.withLock("paracetamol", 5000, () -> {
                        maxInside.accumulateAndGet(inside.incrementAndGet(), Math::max);
                        counter[0]++;
                        inside.decrementAndGet();
                        return null;
                    });
                }
                done.countDown();
            });
        }
        assertTrue(done.await(30, TimeUnit.SECONDS));
        pool.shutdown();
        assertEquals(16 * 500, counter[0]);
        assertEquals(1, maxInside.get());
        assertEquals(0, m.activeLocks(), "lock entries must be cleaned up");
        assertEquals(16 * 500, m.acquisitions());
    }

    @Test void differentKeysDoNotBlockEachOther() throws Exception {
        MedicineLockManager m = new MedicineLockManager();
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> m.withLock("A", 5000, () -> {
            holding.countDown();
            try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return null;
        }));
        holder.start();
        assertTrue(holding.await(5, TimeUnit.SECONDS));
        assertEquals("ok", m.withLock("B", 200, () -> "ok"));   // would time out if B depended on A
        release.countDown();
        holder.join();
        assertEquals(0, m.activeLocks());
    }

    @Test void timesOutInsteadOfBlockingForever() throws Exception {
        MedicineLockManager m = new MedicineLockManager();
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> m.withLock("A", 5000, () -> {
            holding.countDown();
            try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return null;
        }));
        holder.start();
        assertTrue(holding.await(5, TimeUnit.SECONDS));
        LockTimeoutException ex = assertThrows(LockTimeoutException.class, () -> m.withLock("A", 100, () -> "never"));
        assertTrue(ex.isRetryable());
        assertEquals(1, m.timeouts());
        assertEquals(1, m.contentions(), "the blocked attempt is counted as contention");
        release.countDown();
        holder.join();
        assertEquals(0, m.activeLocks());
    }

    @Test void releasesLockWhenActionThrows() {
        MedicineLockManager m = new MedicineLockManager();
        assertThrows(IllegalStateException.class, () -> m.withLock("A", 100, () -> { throw new IllegalStateException("boom"); }));
        assertEquals("again", m.withLock("A", 100, () -> "again"));
        assertEquals(0, m.activeLocks());
    }

    @Test void orderedMultiLockAvoidsDeadlock() throws Exception {
        MedicineLockManager m = new MedicineLockManager();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch done = new CountDownLatch(2);
        AtomicInteger ops = new AtomicInteger();
        // opposite request order - without global ordering this classic pattern deadlocks
        pool.submit(() -> { for (int i = 0; i < 2000; i++) m.withLocks(List.of("A", "B"), 5000, ops::incrementAndGet); done.countDown(); });
        pool.submit(() -> { for (int i = 0; i < 2000; i++) m.withLocks(List.of("B", "A"), 5000, ops::incrementAndGet); done.countDown(); });
        assertTrue(done.await(30, TimeUnit.SECONDS), "deadlock suspected");
        pool.shutdown();
        assertEquals(4000, ops.get());
        assertEquals(0, m.activeLocks());
    }
}
