package com.smartmed.medicine;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.common.PageResponse;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.repository.MedicineTypeRepository;
import com.smartmed.engine.database.repository.PurchaseOrderItemRepository;
import com.smartmed.engine.database.repository.StockBatchRepository;
import com.smartmed.engine.database.repository.SupplierRepository;
import com.smartmed.engine.database.repository.ConsumptionLogRepository;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Medicine master data (FR-02). Updates use targeted {@code $set} with a version check - never a full
 * {@code save()} - so a concurrent stock update to {@code totalQuantity} can never be overwritten.
 */
@Service
public class MedicineService {

    private final MongoTemplate mongo;
    private final MedicineRepository medicines;
    private final MedicineTypeRepository types;
    private final StockBatchRepository batches;
    private final SupplierRepository suppliers;
    private final ConsumptionLogRepository consumption;
    private final PurchaseOrderItemRepository poItems;
    private final AuditService audit;
    private final Clock clock;

    public MedicineService(MongoTemplate mongo, MedicineRepository medicines, MedicineTypeRepository types,
                           StockBatchRepository batches, SupplierRepository suppliers,
                           ConsumptionLogRepository consumption, PurchaseOrderItemRepository poItems,
                           AuditService audit, Clock clock) {
        this.mongo = mongo;
        this.medicines = medicines;
        this.types = types;
        this.batches = batches;
        this.suppliers = suppliers;
        this.consumption = consumption;
        this.poItems = poItems;
        this.audit = audit;
        this.clock = clock;
    }

    /** @param stockStatus OUT | CRITICAL | LOW | OK (optional) */
    public Page<Medicine> search(String q, String typeId, Criticality criticality, String stockStatus, Boolean active,
                                 Pageable pageable) {
        Document f = new Document();
        if (q != null && !q.isBlank()) {
            Document rx = Pages.contains(q);
            f.append("$or", List.of(new Document("name", rx), new Document("genericName", rx),
                    new Document("code", rx)));
        }
        if (typeId != null && !typeId.isBlank()) {
            f.append("typeId", typeId);
        }
        if (criticality != null) {
            f.append("criticality", criticality.name());
        }
        if (active != null) {
            f.append("active", active);
        }
        if (stockStatus != null && !stockStatus.isBlank()) {
            switch (stockStatus.toUpperCase()) {
                case "OUT" -> f.append("totalQuantity", new Document("$lte", 0L));
                case "CRITICAL" -> f.append("$expr", new Document("$and", List.of(
                        new Document("$gt", List.of("$totalQuantity", 0)),
                        new Document("$lte", List.of("$totalQuantity", "$criticalLevel")))));
                case "LOW" -> f.append("$expr", new Document("$and", List.of(
                        new Document("$gt", List.of("$totalQuantity", "$criticalLevel")),
                        new Document("$lte", List.of("$totalQuantity", "$reorderLevel")))));
                case "OK" -> f.append("$expr", new Document("$gt", List.of("$totalQuantity", "$reorderLevel")));
                default -> throw ApiException.badRequest("stockStatus must be OUT, CRITICAL, LOW or OK");
            }
        }
        return Pages.find(mongo, f, pageable, Medicine.class);
    }

    public Medicine get(String id) {
        return medicines.findById(id).orElseThrow(() -> ApiException.notFound("Medicine", id));
    }

    public Medicine create(MedicineRequest r) {
        validate(r);
        String code = r.code().trim().toUpperCase();
        if (medicines.existsByCode(code)) {
            throw ApiException.conflict("DUPLICATE_CODE", "Medicine code already exists: " + code);
        }
        Medicine m = new Medicine();
        apply(m, r);
        m.code = code;
        m.active = r.active() == null || r.active();
        m.createdAt = Instant.now(clock);
        m.updatedAt = m.createdAt;
        m.createdBy = CurrentUser.orSystem().username();
        Medicine saved = medicines.save(m);
        audit.log("MEDICINE", "MEDICINE_CREATED", "Medicine", saved.id, saved.id, saved.name,
                Map.of("code", saved.code, "reorderLevel", saved.reorderLevel));
        return saved;
    }

    public Medicine update(String id, MedicineRequest r) {
        validate(r);
        Medicine cur = get(id);
        String code = r.code().trim().toUpperCase();
        if (!code.equals(cur.code) && medicines.existsByCode(code)) {
            throw ApiException.conflict("DUPLICATE_CODE", "Medicine code already exists: " + code);
        }
        Update u = new Update().set("code", code).set("name", r.name().trim()).set("genericName", r.genericName())
                .set("typeId", r.typeId()).set("form", r.form()).set("strength", r.strength()).set("unit", r.unit())
                .set("reorderLevel", r.reorderLevel()).set("criticalLevel", r.criticalLevel())
                .set("criticality", r.criticality() == null ? Criticality.MEDIUM : r.criticality())
                .set("unitCost", r.unitCost()).set("preferredSupplierId", r.preferredSupplierId())
                .set("active", r.active() == null ? cur.active : r.active())
                .set("updatedAt", Instant.now(clock)).inc("version", 1);
        Criteria c = Criteria.where("_id").is(id);
        if (r.version() != null) {
            c = c.and("version").is(r.version());
        }
        if (mongo.updateFirst(Query.query(c), u, Medicine.class).getModifiedCount() == 0) {
            throw new OptimisticLockingFailureException("Medicine " + id + " was modified concurrently");
        }
        Medicine saved = get(id);
        audit.log("MEDICINE", "MEDICINE_UPDATED", "Medicine", id, id, saved.name,
                Map.of("reorderLevel", saved.reorderLevel, "criticality", String.valueOf(saved.criticality)));
        return saved;
    }

    /**
     * Deletes an unreferenced medicine; a medicine that has batches, history or purchase orders is
     * deactivated instead (references are enforced here because MongoDB has no foreign keys).
     * @return true if it was physically deleted, false if it was deactivated
     */
    public boolean delete(String id) {
        Medicine m = get(id);
        if (m.totalQuantity > 0) {
            throw ApiException.conflict("HAS_STOCK", "Cannot delete a medicine that still has " + m.totalQuantity
                    + " units in stock; write the stock off first");
        }
        boolean referenced = batches.existsByMedicineId(id) || consumption.existsByMedicineId(id)
                || poItems.existsByMedicineId(id);
        if (referenced) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),
                    new Update().set("active", false).set("updatedAt", Instant.now(clock)), Medicine.class);
            audit.log("MEDICINE", "MEDICINE_DEACTIVATED", "Medicine", id, id, m.name, Map.of("reason", "has history"));
            return false;
        }
        medicines.deleteById(id);
        audit.log("MEDICINE", "MEDICINE_DELETED", "Medicine", id, id, m.name, Map.of());
        return true;
    }

    private void validate(MedicineRequest r) {
        if (r.criticalLevel() > r.reorderLevel()) {
            throw ApiException.badRequest("criticalLevel must not exceed reorderLevel");
        }
        if (r.typeId() != null && !r.typeId().isBlank() && !types.existsById(r.typeId())) {
            throw ApiException.badRequest("Unknown medicine type: " + r.typeId());
        }
        if (r.preferredSupplierId() != null && !r.preferredSupplierId().isBlank()
                && !suppliers.existsById(r.preferredSupplierId())) {
            throw ApiException.badRequest("Unknown supplier: " + r.preferredSupplierId());
        }
    }

    private static void apply(Medicine m, MedicineRequest r) {
        m.name = r.name().trim();
        m.genericName = r.genericName();
        m.typeId = r.typeId() == null || r.typeId().isBlank() ? null : r.typeId();
        m.form = r.form();
        m.strength = r.strength();
        m.unit = r.unit();
        m.reorderLevel = r.reorderLevel();
        m.criticalLevel = r.criticalLevel();
        m.criticality = r.criticality() == null ? Criticality.MEDIUM : r.criticality();
        m.unitCost = r.unitCost();
        m.preferredSupplierId = r.preferredSupplierId() == null || r.preferredSupplierId().isBlank() ? null
                : r.preferredSupplierId();
    }

    // ------------------------------------------------------------------ categories (MEDICINE_TYPES)

    public List<MedicineType> listTypes() {
        return types.findAll(org.springframework.data.domain.Sort.by("name"));
    }

    public MedicineType createType(MedicineTypeRequest r) {
        if (types.findByNameIgnoreCase(r.name().trim()).isPresent()) {
            throw ApiException.conflict("DUPLICATE_NAME", "Category already exists: " + r.name());
        }
        MedicineType t = new MedicineType();
        t.name = r.name().trim();
        t.description = r.description();
        t.active = r.active() == null || r.active();
        t.createdAt = Instant.now(clock);
        MedicineType saved = types.save(t);
        audit.log("MEDICINE", "CATEGORY_CREATED", "MedicineType", saved.id, null, null, Map.of("name", saved.name));
        return saved;
    }

    public MedicineType updateType(String id, MedicineTypeRequest r) {
        MedicineType t = types.findById(id).orElseThrow(() -> ApiException.notFound("Category", id));
        types.findByNameIgnoreCase(r.name().trim()).filter(o -> !o.id.equals(id)).ifPresent(o -> {
            throw ApiException.conflict("DUPLICATE_NAME", "Category already exists: " + r.name());
        });
        t.name = r.name().trim();
        t.description = r.description();
        if (r.active() != null) {
            t.active = r.active();
        }
        MedicineType saved = types.save(t);
        audit.log("MEDICINE", "CATEGORY_UPDATED", "MedicineType", id, null, null, Map.of("name", saved.name));
        return saved;
    }

    public void deleteType(String id) {
        MedicineType t = types.findById(id).orElseThrow(() -> ApiException.notFound("Category", id));
        if (medicines.existsByTypeId(id)) {
            throw ApiException.conflict("IN_USE", "Category is used by medicines and cannot be deleted");
        }
        types.deleteById(id);
        audit.log("MEDICINE", "CATEGORY_DELETED", "MedicineType", id, null, null, Map.of("name", t.name));
    }

    public PageResponse<Medicine> searchPage(String q, String typeId, Criticality c, String status, Boolean active,
                                             Pageable p) {
        return PageResponse.of(search(q, typeId, c, status, active, p));
    }
}
