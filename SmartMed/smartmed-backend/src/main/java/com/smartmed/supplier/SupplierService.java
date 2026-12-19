package com.smartmed.supplier;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.SupplierRepository;
import com.smartmed.engine.database.service.Pages;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

@Service
public class SupplierService {

    private final SupplierRepository suppliers;
    private final MongoTemplate mongo;
    private final AuditService audit;
    private final Clock clock;

    public SupplierService(SupplierRepository suppliers, MongoTemplate mongo, AuditService audit, Clock clock) {
        this.suppliers = suppliers;
        this.mongo = mongo;
        this.audit = audit;
        this.clock = clock;
    }

    public Page<Supplier> search(String q, Boolean active, Pageable pageable) {
        Document f = new Document();
        if (q != null && !q.isBlank()) {
            f.append("name", Pages.contains(q));
        }
        if (active != null) {
            f.append("active", active);
        }
        return Pages.find(mongo, f, pageable, Supplier.class);
    }

    public Supplier get(String id) {
        return suppliers.findById(id).orElseThrow(() -> ApiException.notFound("Supplier", id));
    }

    public Supplier create(SupplierRequest r) {
        if (suppliers.existsByNameIgnoreCase(r.name().trim())) {
            throw ApiException.conflict("DUPLICATE_NAME", "Supplier already exists: " + r.name());
        }
        Supplier s = new Supplier();
        apply(s, r);
        s.active = r.active() == null || r.active();
        s.createdAt = Instant.now(clock);
        Supplier saved = suppliers.save(s);
        audit.log("PROCUREMENT", "SUPPLIER_CREATED", "Supplier", saved.id, null, null, Map.of("name", saved.name));
        return saved;
    }

    public Supplier update(String id, SupplierRequest r) {
        Supplier s = get(id);
        if (r.version() != null && !r.version().equals(s.version)) {
            throw new org.springframework.dao.OptimisticLockingFailureException("Supplier modified concurrently");
        }
        if (!s.name.equalsIgnoreCase(r.name().trim()) && suppliers.existsByNameIgnoreCase(r.name().trim())) {
            throw ApiException.conflict("DUPLICATE_NAME", "Supplier already exists: " + r.name());
        }
        apply(s, r);
        if (r.active() != null) {
            s.active = r.active();
        }
        Supplier saved = suppliers.save(s);
        audit.log("PROCUREMENT", "SUPPLIER_UPDATED", "Supplier", id, null, null, Map.of("name", saved.name,
                "active", saved.active));
        return saved;
    }

    private static void apply(Supplier s, SupplierRequest r) {
        s.name = r.name().trim();
        s.contactPerson = r.contactPerson();
        s.email = r.email();
        s.phone = r.phone();
        s.address = r.address();
        s.leadTimeDays = r.leadTimeDays();
    }
}
