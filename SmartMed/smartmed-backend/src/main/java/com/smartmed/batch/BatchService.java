package com.smartmed.batch;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.repository.StockBatchRepository;
import com.smartmed.engine.database.repository.SupplierRepository;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.inventory.StockEventService;
import com.smartmed.medicine.Medicine;
import com.smartmed.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bson.Document;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/** Batch-level inventory management (FR-03). All quantity changes go through the concurrency engine. */
@Service
public class BatchService {

    private final MongoTemplate mongo;
    private final StockBatchRepository batches;
    private final MedicineRepository medicines;
    private final SupplierRepository suppliers;
    private final StockEventService events;
    private final AuditService audit;
    private final Clock clock;

    public BatchService(MongoTemplate mongo, StockBatchRepository batches, MedicineRepository medicines,
                        SupplierRepository suppliers, StockEventService events, AuditService audit, Clock clock) {
        this.mongo = mongo;
        this.batches = batches;
        this.medicines = medicines;
        this.suppliers = suppliers;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    /** @param status ACTIVE | EXPIRED | DEPLETED (optional) */
    public Page<StockBatch> search(String medicineId, String status, Integer expiringWithinDays, String supplierId,
                                   Pageable pageable) {
        Document f = new Document();
        Date today = Pages.date(LocalDate.now(clock));
        if (medicineId != null && !medicineId.isBlank()) {
            f.append("medicineId", medicineId);
        }
        if (supplierId != null && !supplierId.isBlank()) {
            f.append("supplierId", supplierId);
        }
        if (status != null && !status.isBlank()) {
            switch (status.toUpperCase()) {
                case "ACTIVE" -> f.append("quantity", new Document("$gt", 0L)).append("expiryDate", new Document("$gte", today));
                case "EXPIRED" -> f.append("quantity", new Document("$gt", 0L)).append("expiryDate", new Document("$lt", today));
                case "DEPLETED" -> f.append("quantity", new Document("$lte", 0L));
                default -> throw ApiException.badRequest("status must be ACTIVE, EXPIRED or DEPLETED");
            }
        }
        if (expiringWithinDays != null) {
            Date limit = Pages.date(LocalDate.now(clock).plusDays(expiringWithinDays));
            f.append("expiryDate", new Document("$gte", today).append("$lte", limit));
            f.append("quantity", new Document("$gt", 0L));
        }
        return Pages.find(mongo, f, pageable, StockBatch.class);
    }

    public StockBatch get(String id) {
        return batches.findById(id).orElseThrow(() -> ApiException.notFound("Batch", id));
    }

    public StockBatch create(BatchRequests.Create r) {
        Medicine m = medicines.findById(r.medicineId()).orElseThrow(() -> ApiException.badRequest("Unknown medicine: " + r.medicineId()));
        if (r.supplierId() != null && !r.supplierId().isBlank() && !suppliers.existsById(r.supplierId())) {
            throw ApiException.badRequest("Unknown supplier: " + r.supplierId());
        }
        var u = CurrentUser.orSystem();
        String eventId = r.eventId() == null || r.eventId().isBlank() ? "batch-" + UUID.randomUUID() : r.eventId();
        StockEvent ev = StockEvent.builder(eventId, StockEventType.RECEIPT, m.id, r.quantity())
                .batchNumber(r.batchNumber().trim()).supplierId(blankToNull(r.supplierId())).expiryDate(r.expiryDate())
                .user(u.id(), u.username()).reason("Manual batch entry").build();
        StockEventService.Outcome o = events.submit(ev, true);
        StockEventService.throwIfFailed(o.result());
        if (!o.finished()) {
            throw ApiException.unavailable("PENDING", "Batch creation is still being processed (event " + eventId + ")");
        }
        return batches.findByMedicineIdAndBatchNumber(m.id, r.batchNumber().trim())
                .orElseThrow(() -> ApiException.notFound("Batch", r.batchNumber()));
    }

    public StockBatch update(String id, BatchRequests.Update r) {
        StockBatch cur = get(id);
        Medicine m = medicines.findById(cur.medicineId).orElseThrow(() -> ApiException.notFound("Medicine", cur.medicineId));
        if (r.supplierId() != null && !r.supplierId().isBlank() && !suppliers.existsById(r.supplierId())) {
            throw ApiException.badRequest("Unknown supplier: " + r.supplierId());
        }
        Update u = new Update().set("updatedAt", Instant.now(clock)).inc("version", 1);
        boolean meta = false;
        if (r.batchNumber() != null && !r.batchNumber().isBlank() && !r.batchNumber().equals(cur.batchNumber)) {
            u.set("batchNumber", r.batchNumber().trim());
            meta = true;
        }
        if (r.supplierId() != null) {
            u.set("supplierId", blankToNull(r.supplierId()));
            meta = true;
        }
        if (r.expiryDate() != null && !r.expiryDate().equals(cur.expiryDate)) {
            u.set("expiryDate", r.expiryDate());
            meta = true;
        }
        if (meta) {
            Criteria c = Criteria.where("_id").is(id);
            if (r.version() != null) {
                c = c.and("version").is(r.version());
            }
            if (mongo.updateFirst(Query.query(c), u, StockBatch.class).getModifiedCount() == 0) {
                throw new OptimisticLockingFailureException("Batch " + id + " was modified concurrently");
            }
            audit.log("STOCK", "BATCH_UPDATED", "StockBatch", id, m.id, m.name,
                    Map.of("batchNumber", r.batchNumber() == null ? cur.batchNumber : r.batchNumber(),
                            "expiryDate", String.valueOf(r.expiryDate() == null ? cur.expiryDate : r.expiryDate())));
        }
        if (r.quantity() != null && r.quantity() != cur.quantity) {
            if (r.quantity() < 0) {
                throw ApiException.badRequest("quantity must be >= 0");
            }
            var user = CurrentUser.orSystem();
            StockEvent ev = StockEvent.builder("adjust-" + UUID.randomUUID(), StockEventType.ADJUSTMENT, m.id,
                            r.quantity() - cur.quantity).batchId(id).user(user.id(), user.username())
                    .reason(r.reason() == null || r.reason().isBlank() ? "Manual correction" : r.reason()).build();
            StockEventService.Outcome o = events.submit(ev, true);
            StockEventService.throwIfFailed(o.result());
        }
        return get(id);
    }

    public List<StockBatch> forMedicine(String medicineId) {
        return batches.findByMedicineId(medicineId);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
