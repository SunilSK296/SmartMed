package com.smartmed.engine.os.worker;

import static org.junit.jupiter.api.Assertions.*;

import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.events.TransientStockException;
import com.smartmed.engine.os.events.UnitOfWork;
import com.smartmed.engine.os.support.InMemoryEventStore;
import com.smartmed.engine.os.support.InMemoryStockLedger;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StockEngineConcurrencyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    private InMemoryStockLedger ledger;
    private InMemoryEventStore store;
    private StockEngine engine;

    @BeforeEach
    void setUp() {
        ledger = new InMemoryStockLedger(TODAY);
        store = new InMemoryEventStore();
    }

    @AfterEach
    void tearDown() {
        if (engine != null && engine.isRunning()) {
            engine.shutdown(2000);
        }
    }

    private static StockEvent event(String id, StockEventType type, String med, long qty) {
        var b = StockEvent.builder(id, type, med, qty).department("ICU").user("u1", "staff");
        if (type == StockEventType.RECEIPT) {
            b.batchNumber("B-" + id).expiryDate(TODAY.plusDays(365));
        }
        return b.build();
    }

    // ------------------------------------------------------------ 2. Routing
    @Test
    @DisplayName("2. Routing: 5,000 events over many medicines route to exactly ONE worker thread per medicine for all 4 types")
    void routingOverManyMedicines() throws Exception {
        int workers = 8;
        engine = new StockEngine(ledger, store, new StockEngineConfig(workers, 10_000, 4, 5000, 10));
        engine.start();

        int medCount = 40;
        for (int m = 0; m < medCount; m++) {
            ledger.addBatch("m" + m, "INIT", 500_000, TODAY.plusDays(200));
        }

        Map<String, Set<String>> threadPerMedicine = new ConcurrentHashMap<>();
        int events = 5000;
        StockEventType[] types = StockEventType.values(); // CONSUMPTION, RECEIPT, ADJUSTMENT, WRITE_OFF
        List<CompletableFuture<EventResult>> futures = new ArrayList<>(events);

        for (int i = 0; i < events; i++) {
            String med = "m" + (i % medCount);
            StockEventType t = types[i % types.length];
            long qty = 1;
            StockEvent e;
            if (t == StockEventType.ADJUSTMENT || t == StockEventType.WRITE_OFF) {
                String bId = ledger.quantityOf("b" + (i % medCount + 1)) >= 0 ? "b" + (i % medCount + 1) : "b1";
                e = StockEvent.builder("route-" + i, t, med, qty).batchId(bId).department("ICU").user("u", "s").build();
            } else {
                e = event("route-" + i, t, med, qty);
            }
            futures.add(engine.submit(e).future());
        }

        for (CompletableFuture<EventResult> f : futures) {
            EventResult r = f.get(15, TimeUnit.SECONDS);
            threadPerMedicine.computeIfAbsent(r.medicineId(), k -> ConcurrentHashMap.newKeySet()).add(r.workerName());
        }

        for (int m = 0; m < medCount; m++) {
            String med = "m" + m;
            Set<String> workerNames = threadPerMedicine.get(med);
            assertNotNull(workerNames, "Medicine " + med + " had no processed events");
            assertEquals(1, workerNames.size(), "Medicine " + med + " must execute on exactly one worker thread name: " + workerNames);
            int expectedPartition = engine.partitionOf(med);
            String expectedWorker = "smartmed-stock-worker-" + (expectedPartition + 1);
            assertTrue(workerNames.contains(expectedWorker), "Medicine " + med + " must route to " + expectedWorker);
        }
    }

    // ------------------------------------------------------------ 3. No locks in SINGLE_WRITER
    @Test
    @DisplayName("3. No locks in SINGLE_WRITER mode: lock acquisitions, contentions and active locks are 0")
    void noLocksInSingleWriter() throws Exception {
        engine = new StockEngine(ledger, store, new StockEngineConfig(8, 10_000, 4, 5000, 10));
        engine.start();

        for (int m = 0; m < 10; m++) {
            ledger.addBatch("med-" + m, "B1", 10_000, TODAY.plusDays(100));
        }

        List<CompletableFuture<EventResult>> futures = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            futures.add(engine.submit(event("nl-" + i, StockEventType.CONSUMPTION, "med-" + (i % 10), 1)).future());
        }

        for (CompletableFuture<EventResult> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }

        assertTrue(engine.awaitIdle(5000));
        OsMetrics m = engine.metrics();
        assertEquals(0, m.lockAcquisitions(), "lockAcquisitions must be 0 in SINGLE_WRITER mode");
        assertEquals(0, m.lockContentions(), "lockContentions must be 0 in SINGLE_WRITER mode");
        assertEquals(0, m.lockTimeouts(), "lockTimeouts must be 0 in SINGLE_WRITER mode");
        assertEquals(0, m.activeLocks(), "activeLocks must be 0 in SINGLE_WRITER mode");
        assertEquals(0, engine.lockManager().activeLocks());
        assertEquals(0, engine.lockManager().acquisitions());
    }

    // ------------------------------------------------------------ 4. Per-medicine order
    @Test
    @DisplayName("4. Per-medicine order: with one submitting thread, apply order equals submission order with retries")
    void perMedicineOrderWithRetries() throws Exception {
        engine = new StockEngine(ledger, store, new StockEngineConfig(4, 1000, 4, 5000, 20));
        engine.start();

        ledger.addBatch("ordered-med", "B1", 1000, TODAY.plusDays(100));
        ledger.failTransiently("ord-2", 2); // ord-2 fails transiently twice

        List<String> executionOrder = Collections.synchronizedList(new ArrayList<>());
        engine.addListener(new com.smartmed.engine.os.events.StockEventListener() {
            @Override
            public void onCompleted(StockEvent e, EventResult r) {
                if (e.medicineId().equals("ordered-med")) {
                    executionOrder.add(e.eventId());
                }
            }
            @Override
            public void onFailed(StockEvent e, EventResult r) { }
        });

        // Single submitting thread submits sequential events and awaits each result
        for (int i = 1; i <= 5; i++) {
            EventResult r = engine.submit(event("ord-" + i, StockEventType.CONSUMPTION, "ordered-med", 10))
                    .future().get(10, TimeUnit.SECONDS);
            assertTrue(r.isSuccess());
        }

        assertEquals(List.of("ord-1", "ord-2", "ord-3", "ord-4", "ord-5"), executionOrder,
                "Events must complete in exact submission order even with retry of ord-2");
    }

    // ------------------------------------------------------------ 5. Group commit
    @Test
    @DisplayName("5. Group commit: transactional UnitOfWork batches events under load, K=1 gives 1 tx per event")
    void groupCommitUnderLoad() throws Exception {
        class CountingUow implements UnitOfWork {
            final AtomicInteger txCount = new AtomicInteger();
            @Override
            public <T> T inTransaction(Supplier<T> work) {
                txCount.incrementAndGet();
                try {
                    Thread.sleep(2); // simulate database commit latency
                } catch (InterruptedException ignored) { }
                return work.get();
            }
            @Override
            public boolean isTransactional() {
                return true;
            }
        }

        // Test with K = 16
        CountingUow uowK16 = new CountingUow();
        StockEngineConfig cfg16 = new StockEngineConfig(1, 1000, 4, 5000, 10, StockEngineConfig.Mode.SINGLE_WRITER, 16);
        StockEngine engine16 = new StockEngine(ledger, store, cfg16, Clock.systemUTC(), uowK16);
        engine16.start();
        ledger.addBatch("gc-med", "B1", 100_000, TODAY.plusDays(100));

        // Submit 64 events rapidly to 1 partition
        List<CompletableFuture<EventResult>> f16 = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            f16.add(engine16.submit(event("gc16-" + i, StockEventType.CONSUMPTION, "gc-med", 1)).future());
        }
        for (CompletableFuture<EventResult> f : f16) {
            f.get(10, TimeUnit.SECONDS);
        }
        assertTrue(engine16.awaitIdle(5000));
        int txs = uowK16.txCount.get();
        assertTrue(txs < 64, "Transactions (" + txs + ") must be less than 64 events due to group commit");
        assertTrue(engine16.metrics().avgBatchSize() > 1.0, "Average batch size must be > 1: " + engine16.metrics().avgBatchSize());
        assertTrue(engine16.metrics().groupCommits() > 0, "Group commits must be recorded");
        engine16.shutdown(2000);

        // Test with K = 1
        CountingUow uowK1 = new CountingUow();
        StockEngineConfig cfg1 = new StockEngineConfig(1, 1000, 4, 5000, 10, StockEngineConfig.Mode.SINGLE_WRITER, 1);
        StockEngine engine1 = new StockEngine(ledger, store, cfg1, Clock.systemUTC(), uowK1);
        engine1.start();
        List<CompletableFuture<EventResult>> f1 = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            f1.add(engine1.submit(event("gc1-" + i, StockEventType.CONSUMPTION, "gc-med", 1)).future());
        }
        for (CompletableFuture<EventResult> f : f1) {
            f.get(10, TimeUnit.SECONDS);
        }
        assertTrue(engine1.awaitIdle(5000));
        assertEquals(20, uowK1.txCount.get(), "With K=1 each event runs in exactly one transaction");
        assertEquals(1.0, engine1.metrics().avgBatchSize(), 0.001);
        engine1.shutdown(2000);
    }

    // ------------------------------------------------------------ 6. Batch isolation
    @Test
    @DisplayName("6. Batch isolation: one poisoned event (business failure and transient failure) does not fail other events in batch")
    void batchIsolation() throws Exception {
        class RollbackUow implements UnitOfWork {
            @Override
            public <T> T inTransaction(Supplier<T> work) {
                // Simulates Spring TransactionTemplate: if work throws, outer transaction rolls back
                return work.get();
            }
            @Override
            public boolean isTransactional() {
                return true;
            }
        }

        engine = new StockEngine(ledger, store,
                new StockEngineConfig(1, 1000, 4, 5000, 10, StockEngineConfig.Mode.SINGLE_WRITER, 16),
                Clock.systemUTC(), new RollbackUow());
        engine.start();

        ledger.addBatch("iso-med", "B1", 100, TODAY.plusDays(100));

        // Variant A: business failure (insufficient stock)
        // Submit 4 events together where ev-2 asks for 500 (available 100)
        var f1 = engine.submit(event("iso-1", StockEventType.CONSUMPTION, "iso-med", 10)).future();
        var f2 = engine.submit(event("iso-2", StockEventType.CONSUMPTION, "iso-med", 500)).future(); // poisoned
        var f3 = engine.submit(event("iso-3", StockEventType.CONSUMPTION, "iso-med", 10)).future();
        var f4 = engine.submit(event("iso-4", StockEventType.CONSUMPTION, "iso-med", 10)).future();

        assertTrue(f1.get(10, TimeUnit.SECONDS).isSuccess());
        EventResult r2 = f2.get(10, TimeUnit.SECONDS);
        assertFalse(r2.isSuccess());
        assertEquals("INSUFFICIENT_STOCK", r2.errorCode());
        assertTrue(f3.get(10, TimeUnit.SECONDS).isSuccess());
        assertTrue(f4.get(10, TimeUnit.SECONDS).isSuccess());
        assertEquals(70, ledger.total("iso-med"), "100 - 3*10 = 70");

        // Variant B: transient failure
        ledger.failTransiently("iso-transient", 1);
        var f5 = engine.submit(event("iso-5", StockEventType.CONSUMPTION, "iso-med", 5)).future();
        var f6 = engine.submit(event("iso-transient", StockEventType.CONSUMPTION, "iso-med", 5)).future();
        var f7 = engine.submit(event("iso-7", StockEventType.CONSUMPTION, "iso-med", 5)).future();

        assertTrue(f5.get(10, TimeUnit.SECONDS).isSuccess());
        assertTrue(f6.get(10, TimeUnit.SECONDS).isSuccess());
        assertTrue(f7.get(10, TimeUnit.SECONDS).isSuccess());
        assertEquals(55, ledger.total("iso-med"), "70 - 3*5 = 55");
    }

    // ------------------------------------------------------------ 7. Non-transactional UnitOfWork
    @Test
    @DisplayName("7. Non-transactional UnitOfWork works and keeps per-event isolation")
    void nonTransactionalUnitOfWork() throws Exception {
        engine = new StockEngine(ledger, store,
                new StockEngineConfig(2, 1000, 4, 5000, 10, StockEngineConfig.Mode.SINGLE_WRITER, 16),
                Clock.systemUTC(), UnitOfWork.NONE);
        engine.start();

        assertFalse(UnitOfWork.NONE.isTransactional());
        ledger.addBatch("nontx-med", "B1", 50, TODAY.plusDays(100));

        var f1 = engine.submit(event("ntx-1", StockEventType.CONSUMPTION, "nontx-med", 10)).future();
        var f2 = engine.submit(event("ntx-2", StockEventType.CONSUMPTION, "nontx-med", 500)).future(); // fails
        var f3 = engine.submit(event("ntx-3", StockEventType.CONSUMPTION, "nontx-med", 10)).future();

        assertTrue(f1.get(5, TimeUnit.SECONDS).isSuccess());
        assertFalse(f2.get(5, TimeUnit.SECONDS).isSuccess());
        assertTrue(f3.get(5, TimeUnit.SECONDS).isSuccess());
        assertEquals(30, ledger.total("nontx-med"));
    }

    // ------------------------------------------------------------ 8. Supervisor
    @Test
    @DisplayName("8. Supervisor: Throwable/Error does not kill partition thread; repeated failures halt only that partition")
    void supervisorProtectionAndHalt() throws Exception {
        engine = new StockEngine(ledger, store, new StockEngineConfig(2, 1000, 4, 5000, 10));
        engine.start();

        ledger.addBatch("sup-med-0", "B1", 1000, TODAY.plusDays(100));
        ledger.addBatch("sup-med-1", "B1", 1000, TODAY.plusDays(100));

        int p0 = engine.partitionOf("sup-med-0");
        int p1 = (p0 + 1) % 2;
        String med0 = "sup-med-0";
        String med1 = "sup-med-1";
        // Ensure med1 hashes to different partition
        if (engine.partitionOf(med1) == p0) {
            for (int k = 2; k < 100; k++) {
                if (engine.partitionOf("sup-med-" + k) == p1) {
                    med1 = "sup-med-" + k;
                    ledger.addBatch(med1, "B1", 1000, TODAY.plusDays(100));
                    break;
                }
            }
        }

        // Part 1: One Error in partition p0 does NOT kill later events
        ledger.setBeforeApplyHook(med0, () -> {
            throw new AssertionError("Simulated fatal JVM error in partition");
        });
        EventResult errResult = engine.submit(event("crash-1", StockEventType.CONSUMPTION, med0, 10)).future().get(5, TimeUnit.SECONDS);
        assertFalse(errResult.isSuccess());
        assertEquals("INTERNAL_ERROR", errResult.errorCode());

        // Now remove the error hook, partition p0 should continue serving!
        ledger.setBeforeApplyHook(med0, null);
        EventResult goodResult = engine.submit(event("healthy-1", StockEventType.CONSUMPTION, med0, 10)).future().get(5, TimeUnit.SECONDS);
        assertTrue(goodResult.isSuccess(), "Partition thread must keep serving after an Error");

        // Part 2: Induce repeated crashes (>5 crashes in 10s) on partition p0
        ledger.setBeforeApplyHook(med0, () -> {
            throw new Error("repeated crash");
        });
        for (int i = 0; i < 6; i++) {
            EventResult r = engine.submit(event("halt-trigger-" + i, StockEventType.CONSUMPTION, med0, 1)).future().get(5, TimeUnit.SECONDS);
            assertFalse(r.isSuccess());
        }

        // Partition p0 must now be marked HALTED!
        OsMetrics m = engine.metrics();
        PartitionMetrics pm0 = m.partitions().get(p0);
        assertTrue(pm0.halted(), "Partition " + p0 + " must be HALTED after >5 failures");

        // New submits for halted partition p0 return QUEUE_FULL with errorCode PARTITION_HALTED
        SubmitResult s = engine.submit(event("rejected-halted", StockEventType.CONSUMPTION, med0, 1));
        assertEquals(SubmitOutcome.QUEUE_FULL, s.outcome());
        assertEquals("PARTITION_HALTED", s.future().get().errorCode());

        // Part 3: Other partition p1 continues working normally!
        EventResult rOther = engine.submit(event("other-ok", StockEventType.CONSUMPTION, med1, 10)).future().get(5, TimeUnit.SECONDS);
        assertTrue(rOther.isSuccess(), "Partition " + p1 + " must continue working normally");
        assertFalse(engine.metrics().partitions().get(p1).halted());
    }

    // ------------------------------------------------------------ 9. Idempotency without holes
    @Test
    @DisplayName("9. Idempotency: 200-thread duplicate flood and duplicate of unrecovered pre-crash event never return null")
    void idempotencyWithoutHoles() throws Exception {
        engine = new StockEngine(ledger, store, new StockEngineConfig(8, 10_000, 4, 5000, 10));
        engine.start();

        ledger.addBatch("idem-med", "B1", 10_000, TODAY.plusDays(100));

        // 200-thread flood of the exact same event
        int threads = 200;
        CountDownLatch startLatch = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<CompletableFuture<EventResult>> results = new ArrayList<>(threads);

        StockEvent dupEvent = event("dup-flood", StockEventType.CONSUMPTION, "idem-med", 5);
        for (int i = 0; i < threads; i++) {
            results.add(CompletableFuture.supplyAsync(() -> {
                try {
                    startLatch.await();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                return engine.submit(dupEvent).future().join();
            }, pool));
        }

        startLatch.countDown();
        for (CompletableFuture<EventResult> f : results) {
            EventResult r = f.get(10, TimeUnit.SECONDS);
            assertNotNull(r, "Future must NEVER complete with null");
            assertTrue(r.isSuccess());
            assertEquals("dup-flood", r.eventId());
            assertEquals(9995, r.resultingTotal());
        }
        pool.shutdown();
        assertEquals(1, ledger.applyCalls(), "Ledger apply must be called exactly once for duplicate flood");

        // Pre-crash event left in store as QUEUED and not yet recovered
        StockEvent preCrash = event("pre-crash-1", StockEventType.CONSUMPTION, "idem-med", 10);
        store.register(preCrash); // registered in store, status QUEUED

        // Duplicate submission of unrecovered pre-crash event must be re-enqueued and complete with real result
        SubmitResult sub = engine.submit(preCrash);
        assertEquals(SubmitOutcome.DUPLICATE, sub.outcome());
        EventResult recoveredResult = sub.future().get(5, TimeUnit.SECONDS);
        assertNotNull(recoveredResult, "Recovered pre-crash duplicate must never complete with null");
        assertTrue(recoveredResult.isSuccess());
        assertEquals("pre-crash-1", recoveredResult.eventId());
        assertEquals(9985, recoveredResult.resultingTotal());
    }

    // ------------------------------------------------------------ 10. Overload: zero EventStore writes
    @Test
    @DisplayName("10. Overload: when partition is full, EventStore.register is NOT called for rejected requests")
    void overloadZeroEventStoreWrites() throws Exception {
        // workers=1, queueCapacity=2 -> partitionCapacity=2
        engine = new StockEngine(ledger, store, new StockEngineConfig(1, 2, 2, 5000, 10));
        engine.start();

        ledger.addBatch("full-med", "B1", 100_000, TODAY.plusDays(100));

        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ledger.setBeforeApplyHook("full-med", () -> {
            holding.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) { }
        });

        // Occupy worker
        engine.submit(event("blocker", StockEventType.CONSUMPTION, "full-med", 1));
        assertTrue(holding.await(5, TimeUnit.SECONDS));

        // Fill partition queue capacity (2 slots)
        engine.submit(event("fill-1", StockEventType.CONSUMPTION, "full-med", 1));
        engine.submit(event("fill-2", StockEventType.CONSUMPTION, "full-med", 1));

        int registerCallsBefore = store.registerCalls();

        // Submit 5 requests to the full partition
        int rejected = 0;
        for (int i = 0; i < 5; i++) {
            SubmitResult s = engine.submit(event("overflow-" + i, StockEventType.CONSUMPTION, "full-med", 1));
            if (s.outcome() == SubmitOutcome.QUEUE_FULL) {
                rejected++;
                assertEquals("QUEUE_FULL", s.future().get().errorCode());
            }
        }

        assertEquals(5, rejected, "All 5 requests must be rejected with QUEUE_FULL");
        int registerCallsAfter = store.registerCalls();
        assertEquals(registerCallsBefore, registerCallsAfter,
                "EventStore.register must NOT be called for requests rejected due to full partition (0 store writes)");

        release.countDown();
        ledger.setBeforeApplyHook("full-med", null);
        assertTrue(engine.awaitIdle(5000));
    }

    // ------------------------------------------------------------ 11. Skew
    @Test
    @DisplayName("11. Skew: 90% traffic on one medicine preserves conservation and partition metrics show imbalance")
    void trafficSkew() throws Exception {
        int workers = 4;
        engine = new StockEngine(ledger, store, new StockEngineConfig(workers, 10_000, 4, 5000, 10));
        engine.start();

        String hotMed = "hot-skew-medicine";
        ledger.addBatch(hotMed, "B1", 100_000, TODAY.plusDays(100));
        int hotPartition = engine.partitionOf(hotMed);
        List<String> coldMeds = new ArrayList<>();
        for (int m = 0; coldMeds.size() < 9; m++) {
            String cm = "cold-med-" + m;
            if (engine.partitionOf(cm) != hotPartition) {
                coldMeds.add(cm);
                ledger.addBatch(cm, "B1", 10_000, TODAY.plusDays(100));
            }
        }

        int totalEvents = 1000;
        int hotCount = 900;
        int coldCount = 100;

        List<CompletableFuture<EventResult>> futures = new ArrayList<>(totalEvents);
        for (int i = 0; i < totalEvents; i++) {
            if (i < hotCount) {
                futures.add(engine.submit(event("skew-" + i, StockEventType.CONSUMPTION, hotMed, 1)).future());
            } else {
                String coldMed = coldMeds.get((i - hotCount) % coldMeds.size());
                futures.add(engine.submit(event("skew-" + i, StockEventType.CONSUMPTION, coldMed, 1)).future());
            }
        }

        for (CompletableFuture<EventResult> f : futures) {
            assertTrue(f.get(15, TimeUnit.SECONDS).isSuccess());
        }
        assertTrue(engine.awaitIdle(5000));

        // Conservation holds, no negative stock
        assertEquals(100_000 - hotCount, ledger.total(hotMed));
        assertTrue(ledger.total(hotMed) >= 0);

        OsMetrics m = engine.metrics();
        List<PartitionMetrics> pms = m.partitions();
        assertEquals(workers, pms.size());

        PartitionMetrics hotPm = pms.get(hotPartition);
        assertEquals(hotCount, hotPm.processed(), "Hot partition must process all 900 hot events");

        long otherProcessed = 0;
        for (PartitionMetrics pm : pms) {
            if (pm.partition() != hotPartition) {
                otherProcessed += pm.processed();
            }
        }
        assertEquals(coldCount, otherProcessed, "Cold partitions must share the remaining 100 events");
    }

    // ------------------------------------------------------------ 12. Fault isolation & inFlight cleanup
    @Test
    @DisplayName("12. Store.register failure cleans up inFlight so a subsequent retry succeeds")
    void storeRegisterFailureDoesNotLeakInFlight() throws Exception {
        AtomicInteger failFirst = new AtomicInteger(1);
        com.smartmed.engine.os.events.EventStore flakyStore = new com.smartmed.engine.os.events.EventStore() {
            @Override
            public com.smartmed.engine.os.events.RegisterResult register(StockEvent e) {
                if (failFirst.getAndDecrement() > 0) {
                    throw new RuntimeException("Simulated transient store outage");
                }
                return store.register(e);
            }
            @Override public void markProcessing(String id, String worker, int attempt) { store.markProcessing(id, worker, attempt); }
            @Override public void markRetry(String id, int attempt, String err) { store.markRetry(id, attempt, err); }
            @Override public void markCompleted(EventResult r) { store.markCompleted(r); }
            @Override public void markFailed(EventResult r, boolean retryable) { store.markFailed(r, retryable); }
            @Override public void recordDuplicate(String id) { store.recordDuplicate(id); }
            @Override public List<StockEvent> findRecoverable(int limit) { return store.findRecoverable(limit); }
            @Override public java.util.Optional<com.smartmed.engine.os.events.StoredEvent> find(String id) { return store.find(id); }
        };

        engine = new StockEngine(ledger, flakyStore, new StockEngineConfig(2, 100, 4, 5000, 10));
        engine.start();
        ledger.addBatch("flaky-med", "B1", 100, TODAY.plusDays(100));

        StockEvent ev = event("reg-fail-1", StockEventType.CONSUMPTION, "flaky-med", 5);
        assertThrows(RuntimeException.class, () -> engine.submit(ev));

        // Must NOT hang as an orphaned in-flight duplicate; must succeed on retry
        EventResult res = engine.submit(ev).future().get(5, TimeUnit.SECONDS);
        assertTrue(res.isSuccess());
        assertEquals(95, ledger.total("flaky-med"));
    }

    @Test
    @DisplayName("13. Transient RuntimeExceptions during batch replay retry cleanly without halting partition")
    void transientBatchRuntimeExceptionsDoNotHaltPartition() throws Exception {
        UnitOfWork txUow = new UnitOfWork() {
            @Override public <T> T inTransaction(Supplier<T> work) { return work.get(); }
            @Override public boolean isTransactional() { return true; }
        };
        engine = new StockEngine(ledger, store,
                new StockEngineConfig(1, 1000, 4, 5000, 10, StockEngineConfig.Mode.SINGLE_WRITER, 16),
                Clock.systemUTC(), txUow);
        engine.start();
        ledger.addBatch("rt-med", "B1", 1000, TODAY.plusDays(100));

        AtomicInteger remainingTransient = new AtomicInteger(10);
        ledger.setBeforeApplyHook("rt-med", () -> {
            if (remainingTransient.getAndDecrement() > 0) {
                throw new IllegalStateException("Transient DB blip");
            }
        });

        List<CompletableFuture<EventResult>> futures = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            futures.add(engine.submit(event("rt-" + i, StockEventType.CONSUMPTION, "rt-med", 2)).future());
        }
        for (CompletableFuture<EventResult> f : futures) {
            EventResult r = f.get(10, TimeUnit.SECONDS);
            assertTrue(r.isSuccess(), "Expected retry recovery, got: " + r.errorMessage());
        }
        assertFalse(engine.metrics().partitions().get(0).halted(),
                "Transient RuntimeExceptions must not permanently halt the partition");
        assertEquals(984, ledger.total("rt-med"));
    }
}
