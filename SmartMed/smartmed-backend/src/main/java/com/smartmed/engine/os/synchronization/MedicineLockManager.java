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

    public int activeLocks() {
        synchronized (entries) {
            return entries.size();
        }
    }

    public long acquisitions() {
        return acquisitions.sum();
    }

    public long contentions() {
        return contentions.sum();
    }

    public long timeouts() {
        return timeouts.sum();
    }
}
