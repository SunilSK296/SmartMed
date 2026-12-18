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
import com.smartmed.engine.os.events.UnitOfWork;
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
import java.util.concurrent.ConcurrentLinkedDeque;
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
 * <p>Supports two concurrency modes:
 * <ul>
 *   <li><b>SINGLE_WRITER</b> (default): Hash-partitioned single-writer architecture. Each partition
 *       has a dedicated worker thread, bounded queue, supervisor and group commit via {@link UnitOfWork}.
 *       Events for the same medicine are guaranteed to run on the exact same thread without locking.</li>
 *   <li><b>LOCK_BASELINE</b>: Traditional pool of workers consuming from a shared queue, using per-medicine
 *       fair locks via {@link MedicineLockManager}.</li>
 * </ul>
 * </p>
 */
public class StockEngine {

    private static final System.Logger LOG = System.getLogger(StockEngine.class.getName());
    private static final int RECENT = 50;

    private final StockLedger ledger;
    private final EventStore store;
    private final StockEngineConfig config;
    private final Clock clock;
    private final UnitOfWork uow;

    // LOCK_BASELINE mode: single shared queue and lock manager
    private final StockEventQueue sharedQueue;
    private final MedicineLockManager locks = new MedicineLockManager();

    // SINGLE_WRITER mode: N partitions with bounded queues and supervisors
    private final int partitionCount;
    private final int partitionCapacity;
    private final StockEventQueue[] partitionQueues;
    private final PartitionState[] partitions;

    private final Map<String, InFlight> inFlight = new ConcurrentHashMap<>();

    private static final class InFlight {
        final CompletableFuture<EventResult> future = new CompletableFuture<>();
        final java.util.concurrent.CountDownLatch registered = new java.util.concurrent.CountDownLatch(1);
    }
    private final List<StockEventListener> listeners = new CopyOnWriteArrayList<>();
    private final Deque<EventResult> recent = new ConcurrentLinkedDeque<>();
    private final LatencyTracker latency = new LatencyTracker();

    private final LongAdder submitted = new LongAdder();
    private final LongAdder completed = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder duplicates = new LongAdder();
    private final LongAdder retried = new LongAdder();
    private final LongAdder recoveredCount = new LongAdder();
    private final LongAdder queueRejected = new LongAdder();
    private final LongAdder groupCommits = new LongAdder();
    private final LongAdder totalBatches = new LongAdder();
    private final LongAdder totalBatchedEvents = new LongAdder();
    private final AtomicInteger processing = new AtomicInteger();
    private final AtomicInteger pendingRetries = new AtomicInteger();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final long startedMillis;

    private final List<WorkerState> workerStates;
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

    private static final class PartitionState {
        final int id;
        volatile boolean halted;
        final AtomicInteger restarts = new AtomicInteger();
        final LongAdder batches = new LongAdder();
        final Deque<Long> failureTimestamps = new ArrayDeque<>();

        PartitionState(int id) {
            this.id = id;
        }
    }

    public StockEngine(StockLedger ledger, EventStore store, StockEngineConfig config, Clock clock, UnitOfWork uow) {
        this.ledger = ledger;
        this.store = store;
        this.config = config;
        this.clock = clock;
        this.uow = uow != null ? uow : UnitOfWork.NONE;
        this.partitionCount = config.workers();
        this.partitionCapacity = (int) Math.ceil((double) config.queueCapacity() / partitionCount);
        this.sharedQueue = new StockEventQueue(config.queueCapacity());
        this.partitionQueues = new StockEventQueue[partitionCount];
        PartitionState[] pstates = new PartitionState[partitionCount];
        for (int i = 0; i < partitionCount; i++) {
            partitionQueues[i] = new StockEventQueue(partitionCapacity);
            pstates[i] = new PartitionState(i);
        }
        this.partitions = pstates;

        List<WorkerState> wsList = new ArrayList<>();
        for (int i = 1; i <= config.workers(); i++) {
            wsList.add(new WorkerState("smartmed-stock-worker-" + i));
        }
        this.workerStates = Collections.unmodifiableList(wsList);
        this.startedMillis = clock.millis();
    }

    public StockEngine(StockLedger ledger, EventStore store, StockEngineConfig config, Clock clock) {
        this(ledger, store, config, clock, UnitOfWork.NONE);
    }

    public StockEngine(StockLedger ledger, EventStore store, StockEngineConfig config) {
        this(ledger, store, config, Clock.systemUTC(), UnitOfWork.NONE);
    }

    public StockEngine(StockLedger ledger, EventStore store, StockEngineConfig config, UnitOfWork uow) {
        this(ledger, store, config, Clock.systemUTC(), uow);
    }

    public StockEngineConfig config() {
        return config;
    }

    /** Maps a medicineId to a partition index in [0, N-1]. */
    public int partitionOf(String medicineId) {
        if (medicineId == null) {
            return 0;
        }
        return Math.floorMod(medicineId.hashCode(), partitionCount);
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

        if (config.mode() == StockEngineConfig.Mode.SINGLE_WRITER) {
            for (int i = 0; i < partitionCount; i++) {
                final int p = i;
                WorkerState ws = workerStates.get(p);
                workers.submit(() -> runPartitionSupervisor(p, ws));
            }
        } else {
            for (int i = 0; i < config.workers(); i++) {
                WorkerState ws = workerStates.get(i);
                workers.submit(() -> baselineWorkerLoop(ws));
            }
        }
        LOG.log(System.Logger.Level.INFO, "Stock engine started ({0} mode): {1} workers, queue capacity {2}, batch size {3}",
                config.mode(), config.workers(), config.queueCapacity(), config.batchSize());
    }

    /** Stops accepting work, lets queued events finish (up to the timeout) and stops the threads. */
    public synchronized void shutdown(long timeoutMs) {
        if (!running.get()) {
            return;
        }
        awaitIdle(timeoutMs);
        running.set(false);
        if (retryScheduler != null) {
            retryScheduler.shutdownNow();
        }
        if (workers != null) {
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
    }

    public void addListener(StockEventListener l) {
        listeners.add(l);
    }

    // ------------------------------------------------------------------ producer side

    /**
     * Validates, registers and enqueues an event.
     *
     * <p>Admission order: validate, in-flight check, cheap partition capacity check,
     * THEN store.register, then offer. Rejections due to capacity cause zero EventStore writes.</p>
     */
    public SubmitResult submit(StockEvent event) {
        event.validate();
        if (!running.get()) {
            throw new IllegalStateException("Stock engine is not running");
        }

        int p = partitionOf(event.medicineId());

        if (config.mode() == StockEngineConfig.Mode.SINGLE_WRITER && partitions[p].halted) {
            queueRejected.increment();
            EventResult r = failure(event, "PARTITION_HALTED", "Partition " + p + " is halted", "-", 0,
                    new QueuedEvent(event, 1, System.nanoTime()));
            return new SubmitResult(SubmitOutcome.QUEUE_FULL, event.eventId(), EventStatus.FAILED,
                    CompletableFuture.completedFuture(r));
        }

        InFlight entry = new InFlight();
        InFlight existing = inFlight.putIfAbsent(event.eventId(), entry);
        if (existing != null) {
            duplicates.increment();
            awaitRegistered(existing);
            safeStore(() -> store.recordDuplicate(event.eventId()));
            return new SubmitResult(SubmitOutcome.DUPLICATE, event.eventId(), EventStatus.QUEUED, existing.future);
        }

        boolean full = (config.mode() == StockEngineConfig.Mode.SINGLE_WRITER)
                ? partitionQueues[p].size() >= partitionCapacity
                : sharedQueue.size() >= sharedQueue.capacity();
        if (full) {
            inFlight.remove(event.eventId(), entry);
            entry.registered.countDown();
            queueRejected.increment();
            EventResult r = failure(event, "QUEUE_FULL", "Queue is full - try again shortly", "-", 0,
                    new QueuedEvent(event, 1, System.nanoTime()));
            entry.future.complete(r);
            return new SubmitResult(SubmitOutcome.QUEUE_FULL, event.eventId(), EventStatus.FAILED, entry.future);
        }

        RegisterResult reg;
        try {
            reg = store.register(event);
        } catch (Throwable t) {
            inFlight.remove(event.eventId(), entry);
            throw t;
        } finally {
            entry.registered.countDown();
        }
        if (!reg.created()) {
            duplicates.increment();
            safeStore(() -> store.recordDuplicate(event.eventId()));
            StoredEvent ex = reg.existing();
            if (ex != null && ex.status().isTerminal()) {
                inFlight.remove(event.eventId(), entry);
                EventResult res = ex.result();
                if (res == null) {
                    res = failure(event, "DUPLICATE", "Duplicate event", "-", ex.attempts(),
                            new QueuedEvent(event, ex.attempts(), System.nanoTime()));
                }
                entry.future.complete(res);
                return new SubmitResult(SubmitOutcome.DUPLICATE, event.eventId(), ex.status(), entry.future);
            } else {
                QueuedEvent qe = new QueuedEvent(event, ex != null ? Math.max(1, ex.attempts()) : 1, System.nanoTime());
                boolean queued = (config.mode() == StockEngineConfig.Mode.SINGLE_WRITER)
                        ? partitionQueues[p].offer(qe)
                        : sharedQueue.offer(qe);
                if (queued) {
                    return new SubmitResult(SubmitOutcome.DUPLICATE, event.eventId(),
                            ex != null ? ex.status() : EventStatus.QUEUED, entry.future);
                } else {
                    inFlight.remove(event.eventId(), entry);
                    queueRejected.increment();
                    EventResult r = failure(event, "QUEUE_FULL", "Queue is full - try again shortly", "-", 0, qe);
                    entry.future.complete(r);
                    return new SubmitResult(SubmitOutcome.QUEUE_FULL, event.eventId(), EventStatus.FAILED, entry.future);
                }
            }
        }

        submitted.increment();
        QueuedEvent qe = new QueuedEvent(event, 1, System.nanoTime());
        boolean offered = (config.mode() == StockEngineConfig.Mode.SINGLE_WRITER)
                ? partitionQueues[p].offer(qe)
                : sharedQueue.offer(qe);
        if (!offered) {
            queueRejected.increment();
            inFlight.remove(event.eventId(), entry);
            EventResult r = failure(event, "QUEUE_FULL", "Queue is full - try again shortly", "-", 0, qe);
            safeStore(() -> store.markFailed(r, true));
            entry.future.complete(r);
            return new SubmitResult(SubmitOutcome.QUEUE_FULL, event.eventId(), EventStatus.FAILED, entry.future);
        }
        return new SubmitResult(SubmitOutcome.ACCEPTED, event.eventId(), EventStatus.QUEUED, entry.future);
    }

    private static void awaitRegistered(InFlight entry) {
        boolean interrupted = false;
        while (true) {
            try {
                entry.registered.await();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Re-queues events that were QUEUED/PROCESSING when the process stopped. Safe to call repeatedly. */
    public int recover() {
        int count = 0;
        for (StockEvent e : store.findRecoverable(config.queueCapacity())) {
            InFlight entry = new InFlight();
            entry.registered.countDown();
            InFlight existing = inFlight.putIfAbsent(e.eventId(), entry);
            if (existing != null) {
                continue;
            }
            int p = partitionOf(e.medicineId());
            QueuedEvent qe = new QueuedEvent(e, 1, System.nanoTime());
            boolean enqueued = (config.mode() == StockEngineConfig.Mode.SINGLE_WRITER)
                    ? partitionQueues[p].offer(qe)
                    : sharedQueue.offer(qe);
            if (enqueued) {
                recoveredCount.increment();
                count++;
            } else {
                inFlight.remove(e.eventId(), entry);
            }
        }
        if (count > 0) {
            LOG.log(System.Logger.Level.INFO, "Recovered {0} unfinished events", count);
        }
        return count;
    }

    // ------------------------------------------------------------------ single writer supervisor & consumer

    private void runPartitionSupervisor(int p, WorkerState ws) {
        while (running.get() && !partitions[p].halted) {
            try {
                partitionLoop(p, ws);
            } catch (Throwable t) {
                LOG.log(System.Logger.Level.ERROR, "Supervisor: partition " + p + " loop crashed: " + t.getMessage(), t);
                recordPartitionFailure(p, ws);
                if (running.get() && !partitions[p].halted) {
                    partitions[p].restarts.incrementAndGet();
                    Thread.currentThread().setName("smartmed-stock-worker-" + (p + 1));
                }
            }
        }
        ws.state = partitions[p].halted ? "HALTED" : "STOPPED";
    }

    private void recordPartitionFailure(int p, WorkerState ws) {
        synchronized (partitions[p].failureTimestamps) {
            long now = clock.millis();
            Deque<Long> ts = partitions[p].failureTimestamps;
            while (!ts.isEmpty() && now - ts.peekFirst() > 10_000L) {
                ts.pollFirst();
            }
            ts.addLast(now);
            if (ts.size() > 5) {
                haltPartition(p, ws);
            }
        }
    }

    private void haltPartition(int p, WorkerState ws) {
        partitions[p].halted = true;
        LOG.log(System.Logger.Level.ERROR, "Partition {0} HALTED due to repeated failures (>5 in 10s)", p);
        List<QueuedEvent> drained = partitionQueues[p].drainAll();
        for (QueuedEvent qe : drained) {
            EventResult r = failure(qe.event(), "PARTITION_HALTED", "Partition is halted", ws.name, qe.attempt(), qe);
            safeStore(() -> store.markFailed(r, false));
            finish(qe.event(), r, ws, false);
        }
    }

    private void partitionLoop(int p, WorkerState ws) {
        Thread.currentThread().setName(ws.name);
        while (running.get() && !partitions[p].halted) {
            QueuedEvent qe;
            try {
                qe = partitionQueues[p].poll(200);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            if (qe == null) {
                continue;
            }
            List<QueuedEvent> batch = new ArrayList<>();
            batch.add(qe);
            int k = config.batchSize();
            if (k > 1) {
                partitionQueues[p].drainTo(batch, k - 1);
            }
            processBatch(p, ws, batch);
        }
    }

    private void processBatch(int p, WorkerState ws, List<QueuedEvent> batch) {
        if (batch.isEmpty()) {
            return;
        }
        partitions[p].batches.increment();
        totalBatches.increment();
        totalBatchedEvents.add(batch.size());

        try {
            if (uow.isTransactional() && batch.size() > 1) {
                processTransactionalBatch(p, ws, batch);
            } else {
                for (QueuedEvent qe : batch) {
                    processSingleEvent(p, ws, qe, uow.isTransactional());
                }
            }
        } catch (Throwable t) {
            LOG.log(System.Logger.Level.ERROR, "Throwable caught in partition " + p + " batch: " + t.getMessage(), t);
            recordPartitionFailure(p, ws);
            for (QueuedEvent qe : batch) {
                if (inFlight.containsKey(qe.event().eventId())) {
                    EventResult r = failure(qe.event(), "INTERNAL_ERROR", String.valueOf(t.getMessage()), ws.name,
                            qe.attempt(), qe);
                    safeStore(() -> store.markFailed(r, false));
                    finish(qe.event(), r, ws, false);
                }
            }
        } finally {
            ws.state = partitions[p].halted ? "HALTED" : "IDLE";
            ws.eventId = null;
            ws.medicineId = null;
        }
    }

    private void processTransactionalBatch(int p, WorkerState ws, List<QueuedEvent> batch) {
        for (QueuedEvent qe : batch) {
            safeStore(() -> store.markProcessing(qe.event().eventId(), ws.name, qe.attempt()));
            processing.incrementAndGet();
        }
        ws.state = "PROCESSING";
        ws.eventId = batch.get(0).event().eventId();
        ws.medicineId = batch.get(0).event().medicineId();

        List<LedgerResult> results = null;
        Throwable batchError = null;
        try {
            results = uow.inTransaction(() -> {
                List<LedgerResult> list = new ArrayList<>(batch.size());
                for (QueuedEvent qe : batch) {
                    list.add(ledger.apply(qe.event()));
                }
                return list;
            });
        } catch (Throwable t) {
            batchError = t;
        }

        if (results != null) {
            groupCommits.increment();
            for (int i = 0; i < batch.size(); i++) {
                QueuedEvent qe = batch.get(i);
                LedgerResult lr = results.get(i);
                long ms = elapsedMs(qe);
                EventResult r = new EventResult(qe.event().eventId(), qe.event().type(), qe.event().medicineId(),
                        EventStatus.COMPLETED, qe.event().quantity(), lr.quantityApplied(), lr.allocations(),
                        lr.resultingTotal(), null, null, ws.name, qe.attempt(), ms, Instant.now(clock));
                safeStore(() -> store.markCompleted(r));
                finish(qe.event(), r, ws, true);
                processing.decrementAndGet();
            }
        } else {
            LOG.log(System.Logger.Level.WARNING, "Batch rolled back; replaying one by one. Cause: " + batchError);
            for (QueuedEvent qe : batch) {
                replaySingleInOwnTransaction(p, ws, qe);
            }
        }
    }

    private void replaySingleInOwnTransaction(int p, WorkerState ws, QueuedEvent qe) {
        StockEvent ev = qe.event();
        ws.eventId = ev.eventId();
        ws.medicineId = ev.medicineId();
        try {
            if (partitions[p].halted) {
                EventResult r = failure(ev, "PARTITION_HALTED", "Partition is halted", ws.name, qe.attempt(), qe);
                safeStore(() -> store.markFailed(r, true));
                finish(ev, r, ws, false);
                return;
            }
            LedgerResult lr = uow.inTransaction(() -> ledger.apply(ev));
            long ms = elapsedMs(qe);
            EventResult r = new EventResult(ev.eventId(), ev.type(), ev.medicineId(), EventStatus.COMPLETED,
                    ev.quantity(), lr.quantityApplied(), lr.allocations(), lr.resultingTotal(), null, null,
                    ws.name, qe.attempt(), ms, Instant.now(clock));
            safeStore(() -> store.markCompleted(r));
            finish(ev, r, ws, true);
        } catch (StockOperationException ex) {
            handleFailure(p, ws, qe, ex.getCode(), ex.getMessage(), ex.isRetryable());
        } catch (Throwable ex) {
            if (ex instanceof Error) {
                recordPartitionFailure(p, ws);
                handleFailure(p, ws, qe, "INTERNAL_ERROR", String.valueOf(ex.getMessage()), false);
            } else {
                handleFailure(p, ws, qe, "TRANSIENT_FAILURE", String.valueOf(ex.getMessage()), true);
            }
        } finally {
            processing.decrementAndGet();
        }
    }

    private void processSingleEvent(int p, WorkerState ws, QueuedEvent qe, boolean transactional) {
        StockEvent ev = qe.event();
        ws.state = "PROCESSING";
        ws.eventId = ev.eventId();
        ws.medicineId = ev.medicineId();
        processing.incrementAndGet();
        try {
            safeStore(() -> store.markProcessing(ev.eventId(), ws.name, qe.attempt()));
            LedgerResult lr;
            if (transactional) {
                lr = uow.inTransaction(() -> ledger.apply(ev));
            } else {
                lr = ledger.apply(ev);
            }
            long ms = elapsedMs(qe);
            EventResult r = new EventResult(ev.eventId(), ev.type(), ev.medicineId(), EventStatus.COMPLETED,
                    ev.quantity(), lr.quantityApplied(), lr.allocations(), lr.resultingTotal(), null, null,
                    ws.name, qe.attempt(), ms, Instant.now(clock));
            safeStore(() -> store.markCompleted(r));
            finish(ev, r, ws, true);
        } catch (StockOperationException ex) {
            handleFailure(p, ws, qe, ex.getCode(), ex.getMessage(), ex.isRetryable());
        } catch (Throwable ex) {
            if (ex instanceof Error) {
                recordPartitionFailure(p, ws);
                handleFailure(p, ws, qe, "INTERNAL_ERROR", String.valueOf(ex.getMessage()), false);
            } else {
                handleFailure(p, ws, qe, "TRANSIENT_FAILURE", String.valueOf(ex.getMessage()), true);
            }
        } finally {
            processing.decrementAndGet();
        }
    }

    private void handleFailure(int p, WorkerState ws, QueuedEvent qe, String code, String message, boolean retryable) {
        StockEvent ev = qe.event();
        if (retryable && qe.attempt() < config.maxAttempts() && !partitions[p].halted && running.get()) {
            retried.increment();
            safeStore(() -> store.markRetry(ev.eventId(), qe.attempt(), message));
            long delay = Math.min(5_000L, config.retryBaseDelayMs() * (1L << (qe.attempt() - 1)));
            pendingRetries.incrementAndGet();
            try {
                retryScheduler.schedule(() -> requeueFront(p, qe.nextAttempt()), delay, TimeUnit.MILLISECONDS);
                return;
            } catch (java.util.concurrent.RejectedExecutionException rejected) {
                pendingRetries.decrementAndGet();
            }
        }
        EventResult r = failure(ev, code, message, ws.name, qe.attempt(), qe);
        safeStore(() -> store.markFailed(r, retryable));
        finish(ev, r, ws, false);
    }

    private void requeueFront(int p, QueuedEvent qe) {
        try {
            if (!running.get() || partitions[p].halted) {
                String code = partitions[p].halted ? "PARTITION_HALTED" : "ENGINE_STOPPED";
                String msg = partitions[p].halted ? "Partition is halted" : "Stock engine is shutting down";
                WorkerState ws = workerStates.get(p);
                EventResult r = failure(qe.event(), code, msg, ws.name, qe.attempt(), qe);
                safeStore(() -> store.markFailed(r, true));
                finish(qe.event(), r, ws, false);
                return;
            }
            partitionQueues[p].offerFirst(qe);
        } finally {
            pendingRetries.decrementAndGet();
        }
    }

    // ------------------------------------------------------------------ baseline mode consumer

    private void baselineWorkerLoop(WorkerState ws) {
        Thread.currentThread().setName(ws.name);
        while (running.get()) {
            QueuedEvent qe;
            try {
                qe = sharedQueue.poll(200);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            if (qe == null) {
                continue;
            }
            processBaseline(ws, qe);
        }
        ws.state = "STOPPED";
    }

    private void processBaseline(WorkerState ws, QueuedEvent qe) {
        StockEvent ev = qe.event();
        ws.state = "PROCESSING";
        ws.eventId = ev.eventId();
        ws.medicineId = ev.medicineId();
        processing.incrementAndGet();
        try {
            safeStore(() -> store.markProcessing(ev.eventId(), ws.name, qe.attempt()));
            LedgerResult lr = locks.withLock(ev.medicineId(), config.lockTimeoutMs(), () -> {
                if (uow.isTransactional()) {
                    return uow.inTransaction(() -> ledger.apply(ev));
                }
                return ledger.apply(ev);
            });
            long ms = elapsedMs(qe);
            EventResult r = new EventResult(ev.eventId(), ev.type(), ev.medicineId(), EventStatus.COMPLETED,
                    ev.quantity(), lr.quantityApplied(), lr.allocations(), lr.resultingTotal(), null, null,
                    ws.name, qe.attempt(), ms, Instant.now(clock));
            safeStore(() -> store.markCompleted(r));
            finish(ev, r, ws, true);
        } catch (StockOperationException ex) {
            handleBaselineFailure(ws, qe, ex.getCode(), ex.getMessage(), ex.isRetryable());
        } catch (RuntimeException ex) {
            handleBaselineFailure(ws, qe, "TRANSIENT_FAILURE", String.valueOf(ex.getMessage()), true);
        } finally {
            processing.decrementAndGet();
            ws.state = "IDLE";
            ws.eventId = null;
            ws.medicineId = null;
        }
    }

    private void handleBaselineFailure(WorkerState ws, QueuedEvent qe, String code, String message, boolean retryable) {
        StockEvent ev = qe.event();
        if (retryable && qe.attempt() < config.maxAttempts() && running.get()) {
            retried.increment();
            safeStore(() -> store.markRetry(ev.eventId(), qe.attempt(), message));
            long delay = Math.min(5_000L, config.retryBaseDelayMs() * (1L << (qe.attempt() - 1)));
            pendingRetries.incrementAndGet();
            try {
                retryScheduler.schedule(() -> requeueBaseline(ws, qe.nextAttempt()), delay, TimeUnit.MILLISECONDS);
                return;
            } catch (java.util.concurrent.RejectedExecutionException rejected) {
                pendingRetries.decrementAndGet();
            }
        }
        EventResult r = failure(ev, code, message, ws.name, qe.attempt(), qe);
        safeStore(() -> store.markFailed(r, retryable));
        finish(ev, r, ws, false);
    }

    private void requeueBaseline(WorkerState ws, QueuedEvent qe) {
        if (!running.get()) {
            pendingRetries.decrementAndGet();
            EventResult r = failure(qe.event(), "ENGINE_STOPPED", "Stock engine is shutting down", ws.name, qe.attempt(), qe);
            safeStore(() -> store.markFailed(r, true));
            finish(qe.event(), r, ws, false);
            return;
        }
        if (sharedQueue.offer(qe)) {
            pendingRetries.decrementAndGet();
        } else {
            try {
                retryScheduler.schedule(() -> requeueBaseline(ws, qe), 100, TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.RejectedExecutionException rejected) {
                pendingRetries.decrementAndGet();
                EventResult r = failure(qe.event(), "ENGINE_STOPPED", "Stock engine is shutting down", ws.name, qe.attempt(), qe);
                safeStore(() -> store.markFailed(r, true));
                finish(qe.event(), r, ws, false);
            }
        }
    }

    // ------------------------------------------------------------------ common helpers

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
        recent.addFirst(r);
        while (recent.size() > RECENT) {
            recent.pollLast();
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
        InFlight f = inFlight.remove(ev.eventId());
        if (f != null) {
            f.future.complete(r);
        }
    }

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

    /** Waits until every accepted event has reached a terminal state. */
    public boolean awaitIdle(long timeoutMs) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (System.nanoTime() < deadline) {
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

    public double p99LatencyMs() {
        return latency.p99();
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

        List<EventResult> rec = new ArrayList<>(recent);
        double seconds = Math.max(1.0, (clock.millis() - startedMillis) / 1000.0);

        int qLength;
        int qCap;
        long lockAcq;
        long lockCont;
        long lockTimeo;
        int actLocks;

        List<PartitionMetrics> pMetrics = new ArrayList<>();
        if (config.mode() == StockEngineConfig.Mode.SINGLE_WRITER) {
            int totalQLen = 0;
            int totalQCap = 0;
            for (int i = 0; i < partitionCount; i++) {
                WorkerState ws = workerStates.get(i);
                int pLen = partitionQueues[i].size();
                totalQLen += pLen;
                totalQCap += partitionQueues[i].capacity();
                pMetrics.add(new PartitionMetrics(i, pLen, ws.processed.sum(), ws.failed.sum(),
                        partitions[i].batches.sum(), partitions[i].restarts.get(), partitions[i].halted));
            }
            qLength = totalQLen;
            qCap = totalQCap;
            lockAcq = 0;
            lockCont = 0;
            lockTimeo = 0;
            actLocks = 0;
        } else {
            qLength = sharedQueue.size();
            qCap = sharedQueue.capacity();
            lockAcq = locks.acquisitions();
            lockCont = locks.contentions();
            lockTimeo = locks.timeouts();
            actLocks = locks.activeLocks();
            for (int i = 0; i < config.workers(); i++) {
                WorkerState ws = workerStates.get(i);
                pMetrics.add(new PartitionMetrics(i, qLength, ws.processed.sum(), ws.failed.sum(),
                        partitions[i].batches.sum(), 0, false));
            }
        }

        long tb = totalBatches.sum();
        double avgBatch = tb > 0 ? (double) totalBatchedEvents.sum() / tb : 0.0;

        return new OsMetrics(Instant.now(clock), running.get(), config.workers(), active, qLength,
                qCap, submitted.sum(), processing.get(), completed.sum(), failed.sum(),
                duplicates.sum(), retried.sum(), recoveredCount.sum(), queueRejected.sum(), latency.average(),
                latency.p95(), latency.max(), (completed.sum() + failed.sum()) / seconds, lockAcq,
                lockCont, lockTimeo, actLocks, Collections.unmodifiableList(infos),
                Collections.unmodifiableList(rec), config.mode(), config.batchSize(),
                Collections.unmodifiableList(pMetrics), groupCommits.sum(), avgBatch);
    }
}
