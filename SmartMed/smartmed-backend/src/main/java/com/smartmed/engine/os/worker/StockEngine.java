package com.smartmed.engine.os.worker;

import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.EventStore;
import com.smartmed.engine.os.events.LedgerResult;
import com.smartmed.engine.os.events.RegisterResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventListener;
import com.smartmed.engine.os.events.StockLedger;
import com.smartmed.engine.os.events.StockOperationException;
import com.smartmed.engine.os.events.StoredEvent;
import com.smartmed.engine.os.events.TransientStockException;
import com.smartmed.engine.os.queue.QueuedEvent;
import com.smartmed.engine.os.queue.StockEventQueue;
import com.smartmed.engine.os.synchronization.MedicineLockManager;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * <b>E1 - Concurrency &amp; Stock Engine</b> (Operating Systems).
 *
 * <p>Producer/consumer design: request threads call {@link #submit}, which validates the event,
 * registers it in the durable {@link EventStore} (database-backed idempotency) and places it on a
 * bounded {@link StockEventQueue}. A fixed pool of worker threads takes events from the queue,
 * serialises work per medicine with {@link MedicineLockManager}, and applies the event through the
 * idempotent {@link StockLedger}. Retryable failures are re-queued with exponential back-off;
 * events left unfinished by a crash are re-processed by {@link #recover()}.</p>
 *
 * <p>Exactly-once effect is achieved by <i>at-least-once processing + idempotent application</i>
 * (event store unique key + ledger idempotency), not by the in-memory queue.</p>
 */
public class StockEngine {

    private static final System.Logger LOG = System.getLogger(StockEngine.class.getName());
    private static final int RECENT = 50;

    private final StockLedger ledger;
    private final EventStore store;
    private final StockEngineConfig config;
    private final Clock clock;
    private final StockEventQueue queue;
    private final MedicineLockManager locks = new MedicineLockManager();
    private final Map<String, CompletableFuture<EventResult>> inFlight = new ConcurrentHashMap<>();
    private final List<StockEventListener> listeners = new CopyOnWriteArrayList<>();
    private final Deque<EventResult> recent = new ArrayDeque<>();
    private final LatencyTracker latency = new LatencyTracker();

    private final LongAdder submitted = new LongAdder();
    private final LongAdder completed = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder duplicates = new LongAdder();
    private final LongAdder retried = new LongAdder();
    private final LongAdder recoveredCount = new LongAdder();
    private final LongAdder queueRejected = new LongAdder();
    private final AtomicInteger processing = new AtomicInteger();
    private final AtomicInteger pendingRetries = new AtomicInteger();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final long startedMillis;

    private final List<WorkerState> workerStates = new ArrayList<>();
    private ExecutorService workers;
    private ScheduledExecutorService retryScheduler;

    private static final class WorkerState {
        final String name;
        volatile String state = "IDLE";
        volatile String eventId;
        volatile String medicineId;
        final LongAdder processed = new LongAdder();
        final LongAdder failed = new LongAdder();

        WorkerState(String name) {
            this.name = name;
        }
    }

    public StockEngine(StockLedger ledger, EventStore store, StockEngineConfig config, Clock clock) {
        this.ledger = ledger;
        this.store = store;
        this.config = config;
        this.clock = clock;
        this.queue = new StockEventQueue(config.queueCapacity());
        this.startedMillis = clock.millis();
    }

    public StockEngine(StockLedger ledger, EventStore store, StockEngineConfig config) {
        this(ledger, store, config, Clock.systemUTC());
    }

    // ------------------------------------------------------------------ lifecycle

    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        AtomicInteger n = new AtomicInteger();
        workers = Executors.newFixedThreadPool(config.workers(), r -> {
            Thread t = new Thread(r, "smartmed-stock-worker-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        retryScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "smartmed-stock-retry");
            t.setDaemon(true);
            return t;
        });
        for (int i = 1; i <= config.workers(); i++) {
            WorkerState ws = new WorkerState("smartmed-stock-worker-" + i);
            workerStates.add(ws);
            workers.submit(() -> workerLoop(ws));
        }
        LOG.log(System.Logger.Level.INFO, "Stock engine started: {0} workers, queue capacity {1}",
                config.workers(), config.queueCapacity());
    }

    /** Stops accepting work, lets queued events finish (up to the timeout) and stops the threads. */
    public synchronized void shutdown(long timeoutMs) {
        if (!running.get()) {
            return;
        }
        awaitIdle(timeoutMs);
        running.set(false);
        retryScheduler.shutdownNow();
        workers.shutdown();
        try {
            if (!workers.awaitTermination(2, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            workers.shutdownNow();
        }
    }

    public void addListener(StockEventListener l) {
        listeners.add(l);
    }

    // ------------------------------------------------------------------ producer side

    /**
     * Validates, registers and enqueues an event.
     *
     * @throws com.smartmed.engine.os.events.InvalidStockEventException if the event is invalid
     */
    public SubmitResult submit(StockEvent event) {
        event.validate();
        if (!running.get()) {
            throw new IllegalStateException("Stock engine is not running");
        }
        RegisterResult reg = store.register(event);
        if (!reg.created()) {
            duplicates.increment();
            store.recordDuplicate(event.eventId());
            StoredEvent ex = reg.existing();
            CompletableFuture<EventResult> f = inFlight.get(event.eventId());
            if (f == null) {
                f = CompletableFuture.completedFuture(ex == null ? null : ex.result());
            }
            return new SubmitResult(SubmitOutcome.DUPLICATE, event.eventId(),
                    ex == null ? EventStatus.QUEUED : ex.status(), f);
        }
        CompletableFuture<EventResult> future = new CompletableFuture<>();
        inFlight.put(event.eventId(), future);
        submitted.increment();
        QueuedEvent qe = new QueuedEvent(event, 1, System.nanoTime());
        if (!queue.offer(qe)) {
            queueRejected.increment();
            inFlight.remove(event.eventId());
            EventResult r = failure(event, "QUEUE_FULL", "Queue is full - try again shortly", "-", 0, qe);
            store.markFailed(r, true);
            future.complete(r);
            return new SubmitResult(SubmitOutcome.QUEUE_FULL, event.eventId(), EventStatus.FAILED, future);
        }
        return new SubmitResult(SubmitOutcome.ACCEPTED, event.eventId(), EventStatus.QUEUED, future);
    }

    /** Re-queues events that were QUEUED/PROCESSING when the process stopped. Safe to call repeatedly. */
    public int recover() {
        int count = 0;
        for (StockEvent e : store.findRecoverable(config.queueCapacity())) {
            if (inFlight.containsKey(e.eventId())) {
                continue;
            }
            inFlight.put(e.eventId(), new CompletableFuture<>());
            if (queue.offer(new QueuedEvent(e, 1, System.nanoTime()))) {
                recoveredCount.increment();
                count++;
            } else {
                inFlight.remove(e.eventId());
            }
        }
        if (count > 0) {
            LOG.log(System.Logger.Level.INFO, "Recovered {0} unfinished events", count);
        }
        return count;
    }

    // ------------------------------------------------------------------ consumer side

    private void workerLoop(WorkerState ws) {
        while (running.get()) {
            QueuedEvent qe;
            try {
                qe = queue.poll(200);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            if (qe == null) {
                continue;
            }
            process(ws, qe);
        }
        ws.state = "STOPPED";
    }

    private void process(WorkerState ws, QueuedEvent qe) {
        StockEvent ev = qe.event();
        ws.state = "PROCESSING";
        ws.eventId = ev.eventId();
        ws.medicineId = ev.medicineId();
        processing.incrementAndGet();
        try {
            safeStore(() -> store.markProcessing(ev.eventId(), ws.name, qe.attempt()));
            LedgerResult lr = locks.withLock(ev.medicineId(), config.lockTimeoutMs(), () -> ledger.apply(ev));
            long ms = elapsedMs(qe);
            EventResult r = new EventResult(ev.eventId(), ev.type(), ev.medicineId(), EventStatus.COMPLETED,
                    ev.quantity(), lr.quantityApplied(), lr.allocations(), lr.resultingTotal(), null, null,
                    ws.name, qe.attempt(), ms, Instant.now(clock));
            store.markCompleted(r);
            finish(ev, r, ws, true);
        } catch (StockOperationException ex) {
            handleFailure(ws, qe, ex.getCode(), ex.getMessage(), ex.isRetryable());
        } catch (RuntimeException ex) {
            // unknown infrastructure error (e.g. database down): treat as transient
            handleFailure(ws, qe, "TRANSIENT_FAILURE", String.valueOf(ex.getMessage()), true);
        } finally {
            processing.decrementAndGet();
            ws.state = "IDLE";
            ws.eventId = null;
            ws.medicineId = null;
        }
    }

    private void handleFailure(WorkerState ws, QueuedEvent qe, String code, String message, boolean retryable) {
        StockEvent ev = qe.event();
        if (retryable && qe.attempt() < config.maxAttempts()) {
            retried.increment();
            safeStore(() -> store.markRetry(ev.eventId(), qe.attempt(), message));
            long delay = Math.min(5_000L, config.retryBaseDelayMs() * (1L << (qe.attempt() - 1)));
            pendingRetries.incrementAndGet();
            retryScheduler.schedule(() -> requeue(qe.nextAttempt()), delay, TimeUnit.MILLISECONDS);
            return;
        }
        EventResult r = failure(ev, code, message, ws.name, qe.attempt(), qe);
        safeStore(() -> store.markFailed(r, retryable));
        finish(ev, r, ws, false);
    }

    private void requeue(QueuedEvent qe) {
        if (queue.offer(qe)) {
            pendingRetries.decrementAndGet();
        } else {                                          // queue momentarily full: try again shortly
            retryScheduler.schedule(() -> requeue(qe), 100, TimeUnit.MILLISECONDS);
        }
    }

    private EventResult failure(StockEvent ev, String code, String message, String worker, int attempt,
                                QueuedEvent qe) {
        return new EventResult(ev.eventId(), ev.type(), ev.medicineId(), EventStatus.FAILED, ev.quantity(), 0,
                List.of(), -1, code, message, worker, attempt, elapsedMs(qe), Instant.now(clock));
    }

    private void finish(StockEvent ev, EventResult r, WorkerState ws, boolean ok) {
        latency.record(r.latencyMs());
        if (ok) {
            completed.increment();
            ws.processed.increment();
        } else {
            failed.increment();
            ws.failed.increment();
        }
        synchronized (recent) {
            recent.addFirst(r);
            while (recent.size() > RECENT) {
                recent.removeLast();
            }
        }
        for (StockEventListener l : listeners) {
            try {
                if (ok) {
                    l.onCompleted(ev, r);
                } else {
                    l.onFailed(ev, r);
                }
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Event listener failed (isolated): " + e.getMessage(), e);
            }
        }
        CompletableFuture<EventResult> f = inFlight.remove(ev.eventId());
        if (f != null) {
            f.complete(r);
        }
    }

    /** Store updates must never kill a worker: a failing status write is logged and tolerated. */
    private void safeStore(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Event store update failed: " + e.getMessage());
        }
    }

    private long elapsedMs(QueuedEvent qe) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - qe.submittedNanos());
    }

    // ------------------------------------------------------------------ observation

    /** Waits until every accepted event has reached a terminal state (queue, workers and retries all idle). */
    public boolean awaitIdle(long timeoutMs) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (System.nanoTime() < deadline) {
            // inFlight holds every accepted event until it is terminal (queued, running or waiting to retry)
            if (inFlight.isEmpty()) {
                return true;
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    public MedicineLockManager lockManager() {
        return locks;
    }

    public boolean isRunning() {
        return running.get();
    }

    public OsMetrics metrics() {
        List<WorkerInfo> infos = new ArrayList<>();
        int active = 0;
        for (WorkerState w : workerStates) {
            if ("PROCESSING".equals(w.state)) {
                active++;
            }
            infos.add(new WorkerInfo(w.name, w.state, w.eventId, w.medicineId, w.processed.sum(), w.failed.sum()));
        }
        List<EventResult> rec;
        synchronized (recent) {
            rec = new ArrayList<>(recent);
        }
        double seconds = Math.max(1.0, (clock.millis() - startedMillis) / 1000.0);
        return new OsMetrics(Instant.now(clock), running.get(), config.workers(), active, queue.size(),
                queue.capacity(), submitted.sum(), processing.get(), completed.sum(), failed.sum(),
                duplicates.sum(), retried.sum(), recoveredCount.sum(), queueRejected.sum(), latency.average(),
                latency.p95(), latency.max(), (completed.sum() + failed.sum()) / seconds, locks.acquisitions(),
                locks.contentions(), locks.timeouts(), locks.activeLocks(), Collections.unmodifiableList(infos),
                Collections.unmodifiableList(rec));
    }
}
