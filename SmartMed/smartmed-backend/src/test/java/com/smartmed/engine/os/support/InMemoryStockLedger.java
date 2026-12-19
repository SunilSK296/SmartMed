package com.smartmed.engine.os.support;

import com.smartmed.engine.os.events.AllocationLine;
import com.smartmed.engine.os.events.InsufficientStockException;
import com.smartmed.engine.os.events.InvalidStockEventException;
import com.smartmed.engine.os.events.LedgerResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockLedger;
import com.smartmed.engine.os.events.TransientStockException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test double of the database ledger. It is deliberately <b>not</b> atomic on its own: between
 * reading the available stock and writing the new quantities it yields the CPU, so any missing
 * synchronisation in the engine shows up as overselling. Correctness therefore depends on the
 * engine's per-medicine locking - exactly what the tests verify.
 */
public class InMemoryStockLedger implements StockLedger {

    public static final class Batch {
        public final String id;
        public final String number;
        public volatile long quantity;
        public final LocalDate expiry;

        Batch(String id, String number, long quantity, LocalDate expiry) {
            this.id = id;
            this.number = number;
            this.quantity = quantity;
            this.expiry = expiry;
        }
    }

    private final Map<String, List<Batch>> batches = new ConcurrentHashMap<>();
    private final Map<String, LedgerResult> applied = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> transientFailures = new ConcurrentHashMap<>();
    private final Map<String, Runnable> beforeApplyHooks = new ConcurrentHashMap<>();
    private final Set<String> crashAfterApply = ConcurrentHashMap.newKeySet();
    private final AtomicInteger batchSeq = new AtomicInteger();
    private final AtomicInteger applyCalls = new AtomicInteger();
    private final LocalDate today;

    public InMemoryStockLedger(LocalDate today) {
        this.today = today;
    }

    public Batch addBatch(String medicineId, String number, long qty, LocalDate expiry) {
        Batch b = new Batch("b" + batchSeq.incrementAndGet(), number, qty, expiry);
        batches.computeIfAbsent(medicineId, k -> new CopyOnWriteArrayList<>()).add(b);
        return b;
    }

    /** Fail the first {@code times} attempts of this event with a transient error. */
    public void failTransiently(String eventId, int times) {
        transientFailures.put(eventId, new AtomicInteger(times));
    }

    /** Apply the event, then throw (simulates a crash between "stock updated" and "event marked done"). */
    public void crashAfterApply(String eventId) {
        crashAfterApply.add(eventId);
    }

    public long total(String medicineId) {
        return batches.getOrDefault(medicineId, List.of()).stream().mapToLong(b -> b.quantity).sum();
    }

    public long quantityOf(String batchId) {
        return batches.values().stream().flatMap(List::stream).filter(b -> b.id.equals(batchId))
                .mapToLong(b -> b.quantity).findFirst().orElse(-1);
    }

    public int applyCalls() {
        return applyCalls.get();
    }

    public void setBeforeApplyHook(String medicineId, Runnable hook) {
        if (hook == null) {
            beforeApplyHooks.remove(medicineId);
        } else {
            beforeApplyHooks.put(medicineId, hook);
        }
    }

    @Override
    public LedgerResult apply(StockEvent e) {
        applyCalls.incrementAndGet();
        Runnable hook = beforeApplyHooks.get(e.medicineId());
        if (hook != null) {
            hook.run();
        }
        AtomicInteger left = transientFailures.get(e.eventId());
        if (left != null && left.getAndDecrement() > 0) {
            throw new TransientStockException("injected transient failure", null);
        }
        LedgerResult prior = applied.get(e.eventId());
        if (prior != null) {
            return prior;                                  // idempotent replay
        }
        LedgerResult result = switch (e.type()) {
            case CONSUMPTION -> consume(e);
            case RECEIPT -> receive(e);
            case ADJUSTMENT, WRITE_OFF -> adjust(e);
        };
        applied.put(e.eventId(), result);
        if (crashAfterApply.remove(e.eventId())) {
            throw new TransientStockException("injected crash after apply", null);
        }
        return result;
    }

    private LedgerResult consume(StockEvent e) {
        List<Batch> sorted = new ArrayList<>(batches.getOrDefault(e.medicineId(), List.of()));
        sorted.removeIf(b -> b.quantity <= 0 || b.expiry.isBefore(today));
        sorted.sort(Comparator.comparing((Batch b) -> b.expiry).thenComparing(b -> b.id));
        long available = sorted.stream().mapToLong(b -> b.quantity).sum();
        if (available < e.quantity()) {
            throw new InsufficientStockException("Requested " + e.quantity() + " but only " + available + " available");
        }
        Thread.yield();                                    // widen the race window on purpose
        List<AllocationLine> lines = new ArrayList<>();
        long remaining = e.quantity();
        for (Batch b : sorted) {
            if (remaining == 0) {
                break;
            }
            long take = Math.min(remaining, b.quantity);
            b.quantity = b.quantity - take;
            remaining -= take;
            lines.add(new AllocationLine(b.id, b.number, take, b.expiry));
        }
        return new LedgerResult(lines, e.quantity(), total(e.medicineId()));
    }

    private LedgerResult receive(StockEvent e) {
        Batch b = addBatch(e.medicineId(), e.batchNumber(), e.quantity(), e.expiryDate());
        return new LedgerResult(List.of(new AllocationLine(b.id, b.number, e.quantity(), b.expiry)), e.quantity(),
                total(e.medicineId()));
    }

    private LedgerResult adjust(StockEvent e) {
        Batch b = batches.getOrDefault(e.medicineId(), List.of()).stream().filter(x -> x.id.equals(e.batchId()))
                .findFirst().orElseThrow(() -> new InvalidStockEventException("Unknown batch " + e.batchId()));
        long delta = e.type() == com.smartmed.engine.os.events.StockEventType.WRITE_OFF ? -e.quantity() : e.quantity();
        if (b.quantity + delta < 0) {
            throw new InsufficientStockException("Adjustment would make batch negative");
        }
        b.quantity += delta;
        return new LedgerResult(List.of(new AllocationLine(b.id, b.number, delta, b.expiry)), Math.abs(delta),
                total(e.medicineId()));
    }
}
