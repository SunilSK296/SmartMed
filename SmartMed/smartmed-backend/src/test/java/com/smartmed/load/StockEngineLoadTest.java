package com.smartmed.load;

import static org.junit.jupiter.api.Assertions.*;

import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.support.InMemoryEventStore;
import com.smartmed.engine.os.support.InMemoryStockLedger;
import com.smartmed.engine.os.worker.OsMetrics;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.engine.os.worker.StockEngineConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Engine-level load tests (in-memory ledger: they measure the concurrency engine itself, not MongoDB).
 * NFR-02 (>= 100 simultaneous events), NFR-03/04 (no lost, duplicated or negative stock), NFR-14 (>= 99.5 % success
 * in a 10,000-event run) and NFR-01 (average latency < 1 s). The HTTP/Mongo variant lives in load-tests/.
 */
class StockEngineLoadTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    @Test void tenThousandEventsMixedWorkloadWithDuplicatesAndRetries() throws Exception {
        InMemoryStockLedger ledger = new InMemoryStockLedger(TODAY);
        InMemoryEventStore store = new InMemoryEventStore();
        StockEngine engine = new StockEngine(ledger, store, new StockEngineConfig(16, 20_000, 4, 5000, 5));
        engine.start();
        int medicines = 50;
        long initial = 100_000;
        for (int m = 0; m < medicines; m++) {
            ledger.addBatch("m" + m, "A", initial / 2, TODAY.plusDays(30));
            ledger.addBatch("m" + m, "B", initial / 2, TODAY.plusDays(300));
        }
        int events = 10_000;
        Random rnd = new Random(42);
        long[] consumed = new long[medicines];
        long[] received = new long[medicines];
        List<CompletableFuture<EventResult>> futures = new ArrayList<>();
        ExecutorService clients = Executors.newFixedThreadPool(64);
        long t0 = System.nanoTime();
        List<CompletableFuture<Void>> submitted = new ArrayList<>();
        for (int i = 0; i < events; i++) {
            final int k = i;
            final int med = rnd.nextInt(medicines);
            final long qty = 1 + rnd.nextInt(20);
            final boolean receipt = rnd.nextInt(10) == 0;            // 10 % receipts, 90 % consumption
            if (receipt) received[med] += qty; else consumed[med] += qty;
            submitted.add(CompletableFuture.runAsync(() -> {
                StockEvent e = receipt
                        ? StockEvent.builder("ev-" + k, StockEventType.RECEIPT, "m" + med, qty).batchNumber("R" + k)
                            .expiryDate(TODAY.plusDays(200)).build()
                        : StockEvent.builder("ev-" + k, StockEventType.CONSUMPTION, "m" + med, qty).department("ICU").build();
                var s = engine.submit(e);
                synchronized (futures) { futures.add(s.future()); }
                if (k % 25 == 0) engine.submit(e);                    // resubmit: must be rejected as duplicate
            }, clients));
        }
        for (CompletableFuture<Void> f : submitted) f.get(60, TimeUnit.SECONDS);
        assertTrue(engine.awaitIdle(60_000), "engine did not drain");
        long ms = (System.nanoTime() - t0) / 1_000_000;
        clients.shutdown();

        long ok = 0;
        for (CompletableFuture<EventResult> f : futures) if (f.get().isSuccess()) ok++;
        double successRate = 100.0 * ok / events;
        OsMetrics m = engine.metrics();
        for (int i = 0; i < medicines; i++) {
            assertEquals(initial - consumed[i] + received[i], ledger.total("m" + i), "conservation for m" + i);
            assertTrue(ledger.total("m" + i) >= 0);
        }
        assertEquals(events, m.completed() + m.failed());
        assertEquals(events / 25, m.duplicatesRejected(), "every resubmission was rejected");
        assertEquals(0, engine.lockManager().activeLocks());
        assertTrue(successRate >= 99.5, "success rate " + successRate);
        assertTrue(m.avgLatencyMs() < 1000, "avg latency " + m.avgLatencyMs());

        String report = String.format("""
                SmartMed engine load test (in-memory ledger)
                events submitted        : %d (+%d duplicate resubmissions)
                workers / clients       : 16 / 64
                wall-clock              : %d ms  (%.0f events/s)
                success rate            : %.2f %%   (target >= 99.5 %%)
                completed / failed      : %d / %d
                duplicates rejected     : %d
                avg / p95 / max latency : %.1f / %.1f / %d ms  (target avg < 1000 ms)
                lock contentions        : %d of %d acquisitions
                stock conservation      : verified for %d medicines, no negative stock
                """, events, events / 25, ms, events * 1000.0 / Math.max(1, ms), successRate, m.completed(), m.failed(),
                m.duplicatesRejected(), m.avgLatencyMs(), m.p95LatencyMs(), m.maxLatencyMs(), m.lockContentions(),
                m.lockAcquisitions(), medicines);
        System.out.println(report);
        writeReport(report);
        engine.shutdown(2000);
    }

    private static void writeReport(String text) {
        try {
            Path dir = Path.of("target", "reports");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("engine-load-test.txt"), text);
        } catch (IOException ignored) {
            // report is informational
        }
    }
}
