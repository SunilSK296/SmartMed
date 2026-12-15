package com.smartmed.engine.os.queue;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Bounded producer/consumer queue between request threads (producers) and stock workers
 * (consumers), built on {@link LinkedBlockingQueue}. When full, producers are rejected immediately
 * (back-pressure) instead of blocking HTTP threads.
 */
public final class StockEventQueue {

    private final BlockingQueue<QueuedEvent> queue;
    private final int capacity;

    public StockEventQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be > 0");
        }
        this.capacity = capacity;
        this.queue = new LinkedBlockingQueue<>(capacity);
    }

    /** Non-blocking enqueue. @return false if the queue is full. */
    public boolean offer(QueuedEvent e) {
        return queue.offer(e);
    }

    /** Waits up to {@code timeoutMs} for the next event; null on timeout. */
    public QueuedEvent poll(long timeoutMs) throws InterruptedException {
        return queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
    }

    public int size() {
        return queue.size();
    }

    public int capacity() {
        return capacity;
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }
}
