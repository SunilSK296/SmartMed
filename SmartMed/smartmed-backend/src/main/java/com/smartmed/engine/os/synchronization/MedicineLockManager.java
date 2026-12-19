package com.smartmed.engine.os.synchronization;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Per-medicine mutual exclusion using fair {@link ReentrantLock}s.
 *
 * <ul>
 *   <li>Events for the <b>same</b> medicine are serialised; events for different medicines run in parallel.</li>
 *   <li>Lock entries are reference counted and removed when unused, so memory stays bounded.</li>
 *   <li>Acquisition uses {@code tryLock(timeout)} so a stuck holder can never block workers forever.</li>
 *   <li><b>Deadlock avoidance:</b> a single-medicine event holds exactly one lock; when several
 *       medicines must be locked ({@link #withLocks}) they are always acquired in sorted key order
 *       (global lock ordering), which makes circular wait impossible.</li>
 *   <li>Locks are released in {@code finally}, also when the action throws.</li>
 * </ul>
 */
public final class MedicineLockManager {

    private static final class Entry {
        final ReentrantLock lock = new ReentrantLock(true);
        int refs;
    }

    private final Map<String, Entry> entries = new HashMap<>();
    private final LongAdder acquisitions = new LongAdder();
    private final LongAdder contentions = new LongAdder();
    private final LongAdder timeouts = new LongAdder();

    public <T> T withLock(String key, long timeoutMs, Supplier<T> action) {
        Entry e = acquire(key, timeoutMs);
        try {
            return action.get();
        } finally {
            release(key, e);
        }
    }

    /** Locks all keys in sorted order (deadlock-free) and runs the action. */
    public <T> T withLocks(Collection<String> keys, long timeoutMs, Supplier<T> action) {
        List<String> ordered = new ArrayList<>(new TreeSet<>(keys));
        List<Entry> held = new ArrayList<>(ordered.size());
        try {
            for (String k : ordered) {
                held.add(acquire(k, timeoutMs));
            }
            return action.get();
        } finally {
            for (int i = held.size() - 1; i >= 0; i--) {
                release(ordered.get(i), held.get(i));
            }
        }
    }

    private Entry acquire(String key, long timeoutMs) {
        Entry e;
        synchronized (entries) {
            e = entries.computeIfAbsent(key, k -> new Entry());
            e.refs++;
        }
        boolean locked = false;
        try {
            if (e.lock.tryLock()) {
                locked = true;
            } else {
                contentions.increment();
                locked = e.lock.tryLock(timeoutMs, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            dropRef(key, e);
            throw new LockTimeoutException("Interrupted while waiting for lock on medicine " + key);
        }
        if (!locked) {
            timeouts.increment();
            dropRef(key, e);
            throw new LockTimeoutException("Timed out after " + timeoutMs + " ms waiting for lock on medicine " + key);
        }
        acquisitions.increment();
        return e;
    }

    private void release(String key, Entry e) {
        try {
            e.lock.unlock();
        } finally {
            dropRef(key, e);
        }
    }

    private void dropRef(String key, Entry e) {
        synchronized (entries) {
            if (--e.refs == 0) {
                entries.remove(key);
            }
        }
    }

    /** Number of lock entries currently in use (held or awaited). 0 when the system is idle. */
    public int activeLocks() {
        synchronized (entries) {
            return entries.size();
        }
    }

    public long acquisitions() {
        return acquisitions.sum();
    }

    /** How many acquisitions had to wait because another thread held the lock. */
    public long contentions() {
        return contentions.sum();
    }

    public long timeouts() {
        return timeouts.sum();
    }
}
