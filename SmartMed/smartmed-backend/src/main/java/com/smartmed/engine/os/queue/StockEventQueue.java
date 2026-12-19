package com.smartmed.engine.os.queue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public final class StockEventQueue {
    private final Deque<QueuedEvent> deque = new ArrayDeque<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();
    private final int capacity;
    private final AtomicInteger count = new AtomicInteger();

    public StockEventQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be > 0");
        }
        this.capacity = capacity;
    }

    public boolean offer(QueuedEvent e) {
        if (count.get() >= capacity) {
            return false;
        }
        lock.lock();
        try {
            if (deque.size() >= capacity) {
                return false;
            }
            deque.addLast(e);
            count.set(deque.size());
            notEmpty.signal();
            return true;
        } finally {
            lock.unlock();
        }
    }

    public void offerFirst(QueuedEvent e) {
        lock.lock();
        try {
            deque.addFirst(e);
            count.set(deque.size());
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
    }

    public QueuedEvent poll(long timeoutMs) throws InterruptedException {
        long nanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        lock.lockInterruptibly();
        try {
            while (deque.isEmpty()) {
                if (nanos <= 0) {
                    return null;
                }
                nanos = notEmpty.awaitNanos(nanos);
            }
            QueuedEvent e = deque.pollFirst();
            count.set(deque.size());
            return e;
        } finally {
            lock.unlock();
        }
    }

    public int drainTo(List<QueuedEvent> c, int maxElements) {
        lock.lock();
        try {
            int n = Math.min(maxElements, deque.size());
            for (int i = 0; i < n; i++) {
                c.add(deque.pollFirst());
            }
            count.set(deque.size());
            return n;
        } finally {
            lock.unlock();
        }
    }

    public List<QueuedEvent> drainAll() {
        lock.lock();
        try {
            List<QueuedEvent> all = new ArrayList<>(deque);
            deque.clear();
            count.set(0);
            return all;
        } finally {
            lock.unlock();
        }
    }

    public int size() {
        return count.get();
    }

    public int capacity() {
        return capacity;
    }

    public boolean isEmpty() {
        return count.get() == 0;
    }
}
