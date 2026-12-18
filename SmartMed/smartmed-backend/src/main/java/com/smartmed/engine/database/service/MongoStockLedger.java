package com.smartmed.engine.database.service;

import com.smartmed.batch.StockBatch;
import com.smartmed.consumption.ConsumptionAllocation;
import com.smartmed.consumption.ConsumptionLog;
import com.smartmed.engine.database.transaction.FailureInjector;
import com.smartmed.engine.database.transaction.TransactionalExecutor;
import com.smartmed.engine.os.events.AllocationLine;
import com.smartmed.engine.os.events.InsufficientStockException;
import com.smartmed.engine.os.events.InvalidStockEventException;
import com.smartmed.engine.os.events.LedgerResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.events.StockLedger;
import com.smartmed.engine.os.events.StockOperationException;
import com.smartmed.engine.os.events.TransientStockException;
import com.smartmed.medicine.Medicine;
import com.smartmed.supplier.Supplier;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/**
 * <b>E3 - Database engine: the persistent stock ledger</b> (adapter for the E1 {@link StockLedger} port).
 *
 * <h3>Guarantees</h3>
 * <ul>
 *   <li><b>No negative stock:</b> every batch decrement is a single atomic conditional update
 *       ({@code quantity >= take}); MongoDB itself refuses the update otherwise.</li>
 *   <li><b>Idempotency:</b> each batch and medicine document records the ids of the events already applied
 *       ({@code appliedEventIds}); updates carry {@code appliedEventIds != eventId} in their filter, so applying
 *       the same event twice is a no-op. Consumption additionally has a unique {@code eventId} in CONSUMPTION_LOG.</li>
 *   <li><b>All-or-nothing:</b> with replica-set transactions the whole event is one transaction. Without them,
 *       the FEFO plan is written to CONSUMPTION_ALLOCATIONS first (write-ahead journal); a failed attempt
 *       compensates the applied lines, and a crash is resumed from the journal on the next attempt.</li>
 *   <li><b>FEFO:</b> candidate batches are ordered by expiry date (then received date); expired batches are never used.</li>
 * </ul>
 * The engine guarantees mutual exclusion per medicine, so planning and applying are not interleaved with
 * another engine thread working on the same medicine.
 */
@Component
public class MongoStockLedger implements StockLedger {

    /** How many recent event ids each batch / medicine remembers for idempotency. */
    static final int BATCH_APPLIED_WINDOW = 100;
    static final int MEDICINE_APPLIED_WINDOW = 500;

    private final MongoTemplate mongo;
    private final TransactionalExecutor tx;
    private final FailureInjector injector;
    private final Clock clock;

    public MongoStockLedger(MongoTemplate mongo, TransactionalExecutor tx, FailureInjector injector, Clock clock) {
        this.mongo = mongo;
        this.tx = tx;
        this.injector = injector;
        this.clock = clock;
    }

    @Override
    public LedgerResult apply(StockEvent e) {
        try {
            return tx.execute(() -> doApply(e));
        } catch (StockOperationException ex) {
            throw ex;
        } catch (DataAccessException | TransactionException ex) {
            throw new TransientStockException("Database error: " + ex.getMessage(), ex);
        }
    }

    private LedgerResult doApply(StockEvent e) {
        Medicine med = mongo.findById(e.medicineId(), Medicine.class);
        if (med == null) {
            throw new InvalidStockEventException("Unknown medicine: " + e.medicineId());
        }
        return switch (e.type()) {
            case CONSUMPTION -> consume(e, med);
            case RECEIPT -> receive(e, med);
            case ADJUSTMENT, WRITE_OFF -> adjust(e, med);
        };
    }

    // ------------------------------------------------------------------ CONSUMPTION (FEFO)

    private LedgerResult consume(StockEvent e, Medicine med) {
        if (!med.active) {
            throw new InvalidStockEventException("Medicine is inactive: " + med.name);
        }
        ConsumptionLog done = mongo.findOne(Query.query(Criteria.where("eventId").is(e.eventId())), ConsumptionLog.class);
        if (done != null) {
            return replayConsumption(e, done);
        }
        List<ConsumptionAllocation> journal = mongo.find(
                Query.query(Criteria.where("eventId").is(e.eventId())), ConsumptionAllocation.class);
        if (journal.isEmpty()) {
            journal = planFefo(e, med);                                   // throws InsufficientStockException
            mongo.insert(journal, ConsumptionAllocation.class);          // write-ahead journal
        }
        List<ConsumptionAllocation> appliedNow = new ArrayList<>();
        try {
            for (ConsumptionAllocation a : journal) {
                if (decrementBatch(a, e.eventId())) {
                    appliedNow.add(a);
                }
                if (appliedNow.size() == 1) {
                    injector.check(FailureInjector.AFTER_FIRST_BATCH, e.eventId());
                }
            }
            long total = updateMedicineTotal(e.medicineId(), -e.quantity(), e.eventId());
            ConsumptionLog log = new ConsumptionLog();
            log.eventId = e.eventId();
            log.medicineId = med.id;
            log.medicineName = med.name;
            log.quantity = e.quantity();
            log.department = e.department();
            log.userId = e.userId();
            log.username = e.username();
            log.consumedAt = e.occurredAt() != null ? e.occurredAt() : Instant.now(clock);
            log.recordedAt = Instant.now(clock);
            log.allocationCount = journal.size();
            log.demo = med.demo;
            mongo.insert(log);
            return new LedgerResult(lines(journal), e.quantity(), total);
        } catch (RuntimeException ex) {
            if (!tx.enabled()) {
                compensate(journal, e.eventId());                        // transaction would have rolled back
            }
            throw ex;
        }
    }

    private List<ConsumptionAllocation> planFefo(StockEvent e, Medicine med) {
        LocalDate today = LocalDate.now(clock);
        Query q = Query.query(Criteria.where("medicineId").is(med.id).and("quantity").gt(0)
                        .and("expiryDate").gte(today))
                .with(Sort.by(Sort.Direction.ASC, "expiryDate", "receivedDate", "_id"));
        List<StockBatch> candidates = mongo.find(q, StockBatch.class);
        long available = candidates.stream().mapToLong(b -> b.quantity).sum();
        if (available < e.quantity()) {
            throw new InsufficientStockException("Insufficient unexpired stock for " + med.name + ": requested "
                    + e.quantity() + ", available " + available);
        }
        List<ConsumptionAllocation> plan = new ArrayList<>();
        long remaining = e.quantity();
        for (StockBatch b : candidates) {
            if (remaining == 0) {
                break;
            }
            long take = Math.min(remaining, b.quantity);
            ConsumptionAllocation a = new ConsumptionAllocation();
            a.eventId = e.eventId();
            a.medicineId = med.id;
            a.batchId = b.id;
            a.batchNumber = b.batchNumber;
            a.quantity = take;
            a.expiryDate = b.expiryDate;
            a.demo = med.demo;
            plan.add(a);
            remaining -= take;
        }
        return plan;
    }

    /** Idempotent atomic decrement. @return true if applied now, false if it had already been applied. */
    private boolean decrementBatch(ConsumptionAllocation a, String eventId) {
        Query q = Query.query(Criteria.where("_id").is(a.batchId).and("quantity").gte(a.quantity)
                .and("appliedEventIds").ne(eventId));
        StockBatch updated = mongo.findAndModify(q, quantityUpdate(-a.quantity, 0, eventId, BATCH_APPLIED_WINDOW),
                FindAndModifyOptions.options().returnNew(true), StockBatch.class);
        if (updated != null) {
            return true;
        }
        StockBatch current = mongo.findById(a.batchId, StockBatch.class);
        if (current != null && current.appliedEventIds != null && current.appliedEventIds.contains(eventId)) {
            return false;                                                 // replay: already applied
        }
        throw new InsufficientStockException("Batch " + a.batchNumber + " no longer has " + a.quantity
                + " units available (modified concurrently)");
    }

    /** Reverts the lines of a failed attempt (idempotent) and deletes the journal. */
    private void compensate(List<ConsumptionAllocation> journal, String eventId) {
        try {
            long revertedTotal = 0;
            String medicineId = null;
            for (ConsumptionAllocation a : journal) {
                medicineId = a.medicineId;
                Query q = Query.query(Criteria.where("_id").is(a.batchId).and("appliedEventIds").is(eventId));
                Document upd = new Document("$inc", new Document("quantity", a.quantity).append("version", 1L))
                        .append("$set", new Document("updatedAt", Date.from(Instant.now(clock))))
                        .append("$pull", new Document("appliedEventIds", eventId));
                mongo.updateFirst(q, Update.fromDocument(upd), StockBatch.class);
                revertedTotal += a.quantity;
            }
            if (medicineId != null && revertedTotal > 0) {
                Query mq = Query.query(Criteria.where("_id").is(medicineId).and("appliedEventIds").is(eventId));
                Document mUpd = new Document("$inc", new Document("totalQuantity", revertedTotal))
                        .append("$set", new Document("updatedAt", Date.from(Instant.now(clock))))
                        .append("$pull", new Document("appliedEventIds", eventId));
                mongo.updateFirst(mq, Update.fromDocument(mUpd), Medicine.class);
            }
            mongo.remove(Query.query(Criteria.where("eventId").is(eventId)), ConsumptionAllocation.class);
        } catch (RuntimeException comp) {
            // Journal is kept: the next attempt resumes forward from it, so no stock is lost or double-applied.
        }
    }

    private LedgerResult replayConsumption(StockEvent e, ConsumptionLog log) {
        List<ConsumptionAllocation> journal = mongo.find(
                Query.query(Criteria.where("eventId").is(e.eventId())), ConsumptionAllocation.class);
        Medicine med = mongo.findById(e.medicineId(), Medicine.class);
        return new LedgerResult(lines(journal), log.quantity, med == null ? 0 : med.totalQuantity);
    }

    private static List<AllocationLine> lines(List<ConsumptionAllocation> allocs) {
        return allocs.stream().map(a -> new AllocationLine(a.batchId, a.batchNumber, a.quantity, a.expiryDate)).toList();
    }

    // ------------------------------------------------------------------ RECEIPT

    private LedgerResult receive(StockEvent e, Medicine med) {
        if (!med.active) {
            throw new InvalidStockEventException("Medicine is inactive: " + med.name);
        }
        LocalDate today = LocalDate.now(clock);
        StockBatch batch = mongo.findOne(Query.query(Criteria.where("medicineId").is(med.id)
                .and("appliedEventIds").is(e.eventId())), StockBatch.class);
        if (batch == null) {
            if (e.expiryDate().isBefore(today)) {
                throw new InvalidStockEventException("Cannot receive stock that is already expired (" + e.expiryDate() + ")");
            }
            if (e.supplierId() != null && !mongo.exists(Query.query(Criteria.where("_id").is(e.supplierId())), Supplier.class)) {
                throw new InvalidStockEventException("Unknown supplier: " + e.supplierId());
            }
            batch = addToOrCreateBatch(e, med);
        }
        long total = updateMedicineTotal(med.id, e.quantity(), e.eventId());
        return new LedgerResult(List.of(new AllocationLine(batch.id, batch.batchNumber, e.quantity(), batch.expiryDate)),
                e.quantity(), total);
    }

    private StockBatch addToOrCreateBatch(StockEvent e, Medicine med) {
        StockBatch existing = mongo.findOne(Query.query(Criteria.where("medicineId").is(med.id)
                .and("batchNumber").is(e.batchNumber())), StockBatch.class);
        if (existing != null) {
            return topUp(e, existing);
        }
        StockBatch b = new StockBatch();
        b.medicineId = med.id;
        b.batchNumber = e.batchNumber();
        b.supplierId = e.supplierId();
        b.quantity = e.quantity();
        b.initialQuantity = e.quantity();
        b.expiryDate = e.expiryDate();
        b.receivedDate = LocalDate.now(clock);
        b.demo = med.demo;
        b.appliedEventIds = new ArrayList<>(List.of(e.eventId()));
        b.createdAt = Instant.now(clock);
        b.updatedAt = b.createdAt;
        try {
            return mongo.insert(b);
        } catch (DuplicateKeyException race) {
            return topUp(e, mongo.findOne(Query.query(Criteria.where("medicineId").is(med.id)
                    .and("batchNumber").is(e.batchNumber())), StockBatch.class));
        }
    }

    private StockBatch topUp(StockEvent e, StockBatch existing) {
        if (existing.expiryDate != null && !existing.expiryDate.equals(e.expiryDate())) {
            throw new InvalidStockEventException("Batch " + e.batchNumber() + " already exists with expiry "
                    + existing.expiryDate + " (received " + e.expiryDate() + ")");
        }
        Query q = Query.query(Criteria.where("_id").is(existing.id).and("appliedEventIds").ne(e.eventId()));
        StockBatch updated = mongo.findAndModify(q, quantityUpdate(e.quantity(), e.quantity(), e.eventId(), BATCH_APPLIED_WINDOW),
                FindAndModifyOptions.options().returnNew(true), StockBatch.class);
        return updated != null ? updated : existing;
    }

    // ------------------------------------------------------------------ ADJUSTMENT / WRITE_OFF

    private LedgerResult adjust(StockEvent e, Medicine med) {
        long delta = e.type() == StockEventType.WRITE_OFF ? -e.quantity() : e.quantity();
        Criteria c = Criteria.where("_id").is(e.batchId()).and("medicineId").is(med.id)
                .and("appliedEventIds").ne(e.eventId());
        if (delta < 0) {
            c = c.and("quantity").gte(-delta);
        }
        Update u = quantityUpdate(delta, 0, e.eventId(), BATCH_APPLIED_WINDOW);
        if (e.type() == StockEventType.WRITE_OFF) {
            u.inc("writtenOffQuantity", e.quantity());
        }
        StockBatch updated = mongo.findAndModify(Query.query(c), u, FindAndModifyOptions.options().returnNew(true),
                StockBatch.class);
        StockBatch batch = updated;
        if (updated == null) {
            StockBatch current = mongo.findById(e.batchId(), StockBatch.class);
            if (current == null || !med.id.equals(current.medicineId)) {
                throw new InvalidStockEventException("Unknown batch " + e.batchId() + " for medicine " + med.name);
            }
            if (current.appliedEventIds == null || !current.appliedEventIds.contains(e.eventId())) {
                throw new InsufficientStockException("Batch " + current.batchNumber + " holds " + current.quantity
                        + " units; cannot remove " + (-delta));
            }
            batch = current;                                                // replay
        }
        long total = updateMedicineTotal(med.id, delta, e.eventId());
        return new LedgerResult(List.of(new AllocationLine(batch.id, batch.batchNumber, delta, batch.expiryDate)),
                Math.abs(delta), total);
    }

    // ------------------------------------------------------------------ shared helpers

    /** Idempotently applies {@code delta} to the denormalised medicine total; returns the resulting total. */
    private long updateMedicineTotal(String medicineId, long delta, String eventId) {
        Query q = Query.query(Criteria.where("_id").is(medicineId).and("appliedEventIds").ne(eventId));
        Document upd = new Document("$inc", new Document("totalQuantity", delta))
                .append("$set", new Document("updatedAt", Date.from(Instant.now(clock))))
                .append("$push", new Document("appliedEventIds",
                        new Document("$each", List.of(eventId)).append("$slice", -MEDICINE_APPLIED_WINDOW)));
        Medicine m = mongo.findAndModify(q, Update.fromDocument(upd), FindAndModifyOptions.options().returnNew(true),
                Medicine.class);
        if (m == null) {
            m = mongo.findById(medicineId, Medicine.class);               // already applied (replay)
        }
        return m == null ? 0 : m.totalQuantity;
    }

    private Update quantityUpdate(long delta, long initialDelta, String eventId, int window) {
        Document inc = new Document("quantity", delta).append("version", 1L);
        if (initialDelta != 0) {
            inc.append("initialQuantity", initialDelta);
        }
        Document upd = new Document("$inc", inc)
                .append("$set", new Document("updatedAt", Date.from(Instant.now(clock))))
                .append("$push", new Document("appliedEventIds",
                        new Document("$each", List.of(eventId)).append("$slice", -window)));
        return Update.fromDocument(upd);
    }
}
