package com.smartmed.engine.os.worker;

import static org.junit.jupiter.api.Assertions.*;

import com.smartmed.engine.os.events.AllocationLine;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.InvalidStockEventException;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.support.InMemoryEventStore;
import com.smartmed.engine.os.support.InMemoryStockLedger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StockEngineTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    private InMemoryStockLedger ledger;
    private InMemoryEventStore store;
    private StockEngine engine;

    @BeforeEach void setUp() {
        ledger = new InMemoryStockLedger(TODAY);
        store = new InMemoryEventStore();
        engine = newEngine(new StockEngineConfig(8, 10_000, 4, 5_000, 10));
        engine.start();
    }

    @AfterEach void tearDown() {
        engine.shutdown(2000);
    }

    protected StockEngine newEngine(StockEngineConfig cfg) {
        return new StockEngine(ledger, store, cfg);
    }

    private static StockEvent consume(String id, String med, long qty, String dept) {
        return StockEvent.builder(id, StockEventType.CONSUMPTION, med, qty).department(dept).user("u1", "staff").build();
    }

    // ------------------------------------------------------------ spec demonstration

    @Test @DisplayName("Demo: 100 Paracetamol, concurrent 30 + 40 + 50 never over-deducts")
    void paracetamolDemo() throws Exception {
        ledger.addBatch("para", "PCM-1", 100, TODAY.plusDays(200));
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService clients = Executors.newFixedThreadPool(3);
        List<CompletableFuture<EventResult>> futures = new ArrayList<>();
        long[] qty = {30, 40, 50};
        String[] dept = {"Dept A", "Dept B", "Dept C"};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            futures.add(CompletableFuture.supplyAsync(() -> {
                try { go.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                return engine.submit(consume("demo-" + k, "para", qty[k], dept[k])).future().join();
            }, clients));
        }
        go.countDown();
        long applied = 0;
        int failures = 0;
        for (CompletableFuture<EventResult> f : futures) {
            EventResult r = f.get(10, TimeUnit.SECONDS);
            if (r.isSuccess()) applied += r.quantityApplied(); else { failures++; assertEquals("INSUFFICIENT_STOCK", r.errorCode()); }
        }
        clients.shutdown();
        assertTrue(applied <= 100, "deducted " + applied);
        assertEquals(100 - applied, ledger.total("para"));
        assertTrue(ledger.total("para") >= 0);
        assertEquals(1, failures, "exactly one of 30/40/50 cannot be served after the other two");
        OsMetrics m = engine.metrics();
        assertEquals(2, m.completed());
        assertEquals(1, m.failed());
        assertEquals(0, m.queueLength());
        assertTrue(m.avgLatencyMs() < 1000);
    }

    // ------------------------------------------------------------ queue + workers

    @Test @DisplayName("events are queued, picked up by named worker threads and completed")
    void queueAndWorkers() throws Exception {
        ledger.addBatch("m1", "B1", 500, TODAY.plusDays(100));
        SubmitResult s = engine.submit(consume("e1", "m1", 10, "ICU"));
        assertEquals(SubmitOutcome.ACCEPTED, s.outcome());
        EventResult r = s.future().get(5, TimeUnit.SECONDS);
        assertTrue(r.isSuccess());
        assertTrue(r.workerName().startsWith("smartmed-stock-worker-"));
        assertEquals(490, r.resultingTotal());
        assertEquals(EventStatus.COMPLETED, store.statusOf("e1"));
    }

    @Test @DisplayName("100+ simultaneous events across medicines: no lost / duplicated updates, no negative stock (NFR-02/03/04)")
    void manySimultaneousEvents() throws Exception {
        int medicines = 10;
        long initial = 1000;
        for (int m = 0; m < medicines; m++) {
            ledger.addBatch("med" + m, "A", initial / 2, TODAY.plusDays(40));
            ledger.addBatch("med" + m, "B", initial / 2, TODAY.plusDays(90));
        }
        int events = 300;
        ExecutorService clients = Executors.newFixedThreadPool(32);
        CountDownLatch go = new CountDownLatch(1);
        List<CompletableFuture<EventResult>> fs = new ArrayList<>();
        for (int i = 0; i < events; i++) {
            final int k = i;
            fs.add(CompletableFuture.supplyAsync(() -> {
                try { go.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                return engine.submit(consume("ev-" + k, "med" + (k % medicines), 3 + (k % 5), "Dept" + (k % 5))).future().join();
            }, clients));
        }
        go.countDown();
        long[] appliedPerMed = new long[medicines];
        for (int i = 0; i < events; i++) {
            EventResult r = fs.get(i).get(30, TimeUnit.SECONDS);
            assertTrue(r.isSuccess(), r.errorMessage());
            appliedPerMed[i % medicines] += r.quantityApplied();
        }
        clients.shutdown();
        for (int m = 0; m < medicines; m++) {
            assertEquals(initial - appliedPerMed[m], ledger.total("med" + m), "conservation for med" + m);
            assertTrue(ledger.total("med" + m) >= 0);
        }
        OsMetrics met = engine.metrics();
        assertEquals(events, met.completed());
        assertEquals(0, met.failed());
        assertTrue(met.avgLatencyMs() < 1000, "avg latency " + met.avgLatencyMs());
        assertEquals(0, engine.lockManager().activeLocks());
    }

    @Test @DisplayName("same-medicine contention never oversells even with a non-atomic ledger")
    void contentionOnOneMedicine() throws Exception {
        ledger.addBatch("hot", "B1", 1000, TODAY.plusDays(60));
        int n = 400;                                           // 400 x 5 = 2000 requested > 1000 available
        List<CompletableFuture<EventResult>> fs = new ArrayList<>();
        for (int i = 0; i < n; i++) fs.add(engine.submit(consume("hot-" + i, "hot", 5, "ER")).future());
        long applied = 0;
        for (CompletableFuture<EventResult> f : fs) {
            EventResult r = f.get(30, TimeUnit.SECONDS);
            if (r.isSuccess()) applied += r.quantityApplied();
        }
        assertEquals(1000, applied, "exactly the available stock is dispensed");
        assertEquals(0, ledger.total("hot"));
        assertTrue(engine.metrics().lockContentions() >= 0);
    }

    // ------------------------------------------------------------ idempotency

    @Test @DisplayName("duplicate event ids are rejected and applied exactly once (concurrent flood)")
    void duplicateRejection() throws Exception {
        ledger.addBatch("dup", "B1", 100, TODAY.plusDays(60));
        int clients = 50;
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger duplicate = new AtomicInteger();
        List<CompletableFuture<Void>> fs = new ArrayList<>();
        for (int i = 0; i < clients; i++) {
            fs.add(CompletableFuture.runAsync(() -> {
                try { go.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                SubmitResult s = engine.submit(consume("same-id", "dup", 10, "ICU"));
                if (s.outcome() == SubmitOutcome.ACCEPTED) accepted.incrementAndGet();
                if (s.outcome() == SubmitOutcome.DUPLICATE) duplicate.incrementAndGet();
            }, pool));
        }
        go.countDown();
        for (CompletableFuture<Void> f : fs) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();
        assertTrue(engine.awaitIdle(5000));
        assertEquals(1, accepted.get());
        assertEquals(clients - 1, duplicate.get());
        assertEquals(90, ledger.total("dup"), "applied exactly once");
        assertEquals(clients - 1, engine.metrics().duplicatesRejected());
        assertEquals(clients - 1, store.duplicatesOf("same-id"));
    }

    @Test @DisplayName("resubmitting a completed event returns the original result without re-applying")
    void replayReturnsStoredResult() throws Exception {
        ledger.addBatch("r", "B1", 50, TODAY.plusDays(60));
        EventResult first = engine.submit(consume("rep", "r", 20, "ER")).future().get(5, TimeUnit.SECONDS);
        SubmitResult again = engine.submit(consume("rep", "r", 20, "ER"));
        assertEquals(SubmitOutcome.DUPLICATE, again.outcome());
        assertEquals(EventStatus.COMPLETED, again.currentStatus());
        assertEquals(first.resultingTotal(), again.future().get(1, TimeUnit.SECONDS).resultingTotal());
        assertEquals(30, ledger.total("r"));
    }

    // ------------------------------------------------------------ business rules

    @Test @DisplayName("insufficient stock fails the event, leaves stock untouched and is not retried")
    void insufficientStock() throws Exception {
        ledger.addBatch("low", "B1", 10, TODAY.plusDays(60));
        EventResult r = engine.submit(consume("big", "low", 11, "ICU")).future().get(5, TimeUnit.SECONDS);
        assertEquals(EventStatus.FAILED, r.status());
        assertEquals("INSUFFICIENT_STOCK", r.errorCode());
        assertEquals(1, r.attempts());
        assertEquals(10, ledger.total("low"));
        assertEquals(0, engine.metrics().retried());
    }

    @Test @DisplayName("FEFO: earliest expiry is consumed first, across batches; expired stock is skipped")
    void fefoAllocation() throws Exception {
        InMemoryStockLedger.Batch late = ledger.addBatch("f", "LATE", 100, TODAY.plusDays(300));
        InMemoryStockLedger.Batch soon = ledger.addBatch("f", "SOON", 40, TODAY.plusDays(20));
        InMemoryStockLedger.Batch mid = ledger.addBatch("f", "MID", 60, TODAY.plusDays(100));
        ledger.addBatch("f", "EXPIRED", 500, TODAY.minusDays(5));
        EventResult r = engine.submit(consume("fefo", "f", 120, "Surgery")).future().get(5, TimeUnit.SECONDS);
        assertTrue(r.isSuccess());
        List<AllocationLine> lines = r.allocations();
        assertEquals(List.of("SOON", "MID", "LATE"), lines.stream().map(AllocationLine::batchNumber).toList());
        assertEquals(List.of(40L, 60L, 20L), lines.stream().map(AllocationLine::quantity).toList());
        assertEquals(0, ledger.quantityOf(soon.id));
        assertEquals(0, ledger.quantityOf(mid.id));
        assertEquals(80, ledger.quantityOf(late.id));
        // the 500 expired units must never be allocatable
        EventResult r2 = engine.submit(consume("fefo2", "f", 81, "Surgery")).future().get(5, TimeUnit.SECONDS);
        assertEquals("INSUFFICIENT_STOCK", r2.errorCode());
    }

    @Test @DisplayName("receipt, adjustment and write-off events update stock")
    void receiptAdjustmentWriteOff() throws Exception {
        StockEvent receipt = StockEvent.builder("rc", StockEventType.RECEIPT, "x", 100).batchNumber("N1")
                .expiryDate(TODAY.plusDays(90)).supplierId("s1").build();
        EventResult rr = engine.submit(receipt).future().get(5, TimeUnit.SECONDS);
        assertEquals(100, rr.resultingTotal());
        String batchId = rr.allocations().get(0).batchId();
        EventResult adj = engine.submit(StockEvent.builder("adj", StockEventType.ADJUSTMENT, "x", -15).batchId(batchId)
                .reason("count correction").build()).future().get(5, TimeUnit.SECONDS);
        assertEquals(85, adj.resultingTotal());
        EventResult wo = engine.submit(StockEvent.builder("wo", StockEventType.WRITE_OFF, "x", 5).batchId(batchId)
                .reason("damaged").build()).future().get(5, TimeUnit.SECONDS);
        assertEquals(80, wo.resultingTotal());
        EventResult bad = engine.submit(StockEvent.builder("adj2", StockEventType.ADJUSTMENT, "x", -500).batchId(batchId)
                .build()).future().get(5, TimeUnit.SECONDS);
        assertEquals(EventStatus.FAILED, bad.status());
        assertEquals(80, ledger.total("x"));
    }

    @Test @DisplayName("invalid events are rejected synchronously and never queued")
    void validation() {
        assertThrows(InvalidStockEventException.class, () -> engine.submit(consume("", "m", 1, "d")));
        assertThrows(InvalidStockEventException.class, () -> engine.submit(consume("v1", "m", 0, "d")));
        assertThrows(InvalidStockEventException.class, () -> engine.submit(consume("v2", "m", 5, " ")));
        assertThrows(InvalidStockEventException.class, () -> engine.submit(
                StockEvent.builder("v3", StockEventType.RECEIPT, "m", 5).build()));
        assertEquals(0, engine.metrics().submitted());
    }

    // ------------------------------------------------------------ failure recovery

    @Test @DisplayName("transient failures are retried with back-off and eventually succeed")
    void retryThenSucceed() throws Exception {
        ledger.addBatch("t", "B1", 100, TODAY.plusDays(60));
        ledger.failTransiently("flaky", 2);
        EventResult r = engine.submit(consume("flaky", "t", 10, "ER")).future().get(10, TimeUnit.SECONDS);
        assertTrue(r.isSuccess());
        assertEquals(3, r.attempts());
        assertEquals(90, ledger.total("t"));
        assertEquals(2, engine.metrics().retried());
    }

    @Test @DisplayName("retries are bounded: exhausted events fail, locks are released, event may be resubmitted")
    void retryExhaustion() throws Exception {
        ledger.addBatch("t2", "B1", 100, TODAY.plusDays(60));
        ledger.failTransiently("doomed", 100);
        EventResult r = engine.submit(consume("doomed", "t2", 10, "ER")).future().get(10, TimeUnit.SECONDS);
        assertEquals(EventStatus.FAILED, r.status());
        assertEquals(4, r.attempts());
        assertEquals(100, ledger.total("t2"));
        assertEquals(0, engine.lockManager().activeLocks());
        // a retryable FAILED event can be resubmitted with the same id
        ledger.failTransiently("doomed", 0);
        SubmitResult again = engine.submit(consume("doomed", "t2", 10, "ER"));
        assertEquals(SubmitOutcome.ACCEPTED, again.outcome());
        assertTrue(again.future().get(5, TimeUnit.SECONDS).isSuccess());
        assertEquals(90, ledger.total("t2"));
    }

    @Test @DisplayName("crash after the ledger applied the event but before status update: replay does not double-apply")
    void crashBetweenApplyAndStatus() throws Exception {
        ledger.addBatch("c", "B1", 100, TODAY.plusDays(60));
        ledger.crashAfterApply("crashy");
        EventResult r = engine.submit(consume("crashy", "c", 25, "ER")).future().get(10, TimeUnit.SECONDS);
        assertTrue(r.isSuccess());
        assertEquals(75, ledger.total("c"), "stock deducted exactly once despite the retry");
        assertEquals(2, ledger.applyCalls());
    }

    @Test @DisplayName("start-up recovery re-processes events left QUEUED/PROCESSING by a crash")
    void startupRecovery() throws Exception {
        ledger.addBatch("rec", "B1", 100, TODAY.plusDays(60));
        // simulate a previous run that registered the event and died before processing it
        store.register(consume("orphan", "rec", 40, "ICU"));
        store.markProcessing("orphan", "dead-worker", 1);
        assertEquals(EventStatus.PROCESSING, store.statusOf("orphan"));
        assertEquals(1, engine.recover());
        assertTrue(engine.awaitIdle(5000));
        assertEquals(EventStatus.COMPLETED, store.statusOf("orphan"));
        assertEquals(60, ledger.total("rec"));
        assertEquals(0, engine.recover(), "nothing left to recover");
        assertEquals(1, engine.metrics().recovered());
    }

    @Test @DisplayName("a failing listener is isolated and does not stop the workers")
    void listenerFailureIsolated() throws Exception {
        ledger.addBatch("l", "B1", 100, TODAY.plusDays(60));
        AtomicInteger calls = new AtomicInteger();
        engine.addListener(new com.smartmed.engine.os.events.StockEventListener() {
            @Override public void onCompleted(StockEvent e, EventResult r) { calls.incrementAndGet(); throw new RuntimeException("notification down"); }
            @Override public void onFailed(StockEvent e, EventResult r) { }
        });
        assertTrue(engine.submit(consume("l1", "l", 5, "ER")).future().get(5, TimeUnit.SECONDS).isSuccess());
        assertTrue(engine.submit(consume("l2", "l", 5, "ER")).future().get(5, TimeUnit.SECONDS).isSuccess());
        assertEquals(2, calls.get());
        assertEquals(90, ledger.total("l"));
    }

    // ------------------------------------------------------------ back-pressure + metrics

    @Test @DisplayName("a full queue rejects new events (back-pressure) and marks them retryable")
    void queueFull() throws Exception {
        engine.shutdown(1000);
        StockEngine small = newEngine(new StockEngineConfig(1, 2, 2, 1000, 10));
        small.start();
        engine = small;
        ledger.addBatch("q", "B1", 100000, TODAY.plusDays(60));
        // block the single worker so the queue fills deterministically
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread blocker = null;
        if (small.config().mode() == StockEngineConfig.Mode.SINGLE_WRITER) {
            ledger.setBeforeApplyHook("q", () -> {
                holding.countDown();
                try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            });
            small.submit(consume("qf-blocker", "q", 1, "ER"));
            assertTrue(holding.await(5, TimeUnit.SECONDS));
        } else {
            blocker = new Thread(() -> small.lockManager().withLock("q", 5000, () -> {
                holding.countDown();
                try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                return null;
            }));
            blocker.start();
            assertTrue(holding.await(5, TimeUnit.SECONDS));
        }
        int rejected = 0;
        for (int i = 0; i < 10; i++) {
            SubmitResult s = small.submit(consume("qf-" + i, "q", 1, "ER"));
            if (s.outcome() == SubmitOutcome.QUEUE_FULL) {
                rejected++;
                assertEquals("QUEUE_FULL", s.future().get().errorCode());
            }
        }
        assertTrue(rejected > 0);
        assertEquals(rejected, small.metrics().queueRejected());
        release.countDown();
        if (blocker != null) {
            blocker.join();
        }
        ledger.setBeforeApplyHook("q", null);
        assertTrue(small.awaitIdle(10_000));
    }

    @Test @DisplayName("metrics expose workers, queue length, throughput and latency")
    void metrics() throws Exception {
        ledger.addBatch("mm", "B1", 10_000, TODAY.plusDays(60));
        List<CompletableFuture<EventResult>> fs = new ArrayList<>();
        for (int i = 0; i < 50; i++) fs.add(engine.submit(consume("mx-" + i, "mm", 1, "ER")).future());
        for (CompletableFuture<EventResult> f : fs) f.get(10, TimeUnit.SECONDS);
        OsMetrics m = engine.metrics();
        assertTrue(m.running());
        assertEquals(8, m.workerCount());
        assertEquals(8, m.workers().size());
        assertEquals(50, m.completed());
        assertEquals(50, m.submitted());
        assertTrue(m.p95LatencyMs() >= 0 && m.maxLatencyMs() >= 0);
        assertEquals(50, m.workers().stream().mapToLong(WorkerInfo::processed).sum());
        assertFalse(m.recent().isEmpty());
        assertEquals(0, m.queueLength());
    }
}
