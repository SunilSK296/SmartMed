package com.smartmed.purchaseorder;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.repository.PurchaseOrderItemRepository;
import com.smartmed.engine.database.repository.PurchaseOrderRepository;
import com.smartmed.engine.database.repository.SupplierRepository;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.database.service.SequenceService;
import com.smartmed.engine.database.transaction.TransactionalExecutor;
import com.smartmed.engine.web.notification.NotificationService;
import com.smartmed.medicine.Medicine;
import com.smartmed.restock.ReorderTask;
import com.smartmed.restock.RestockService;
import com.smartmed.security.CurrentUser;
import com.smartmed.supplier.Supplier;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/** Purchase orders (FR-17). Creating an order links and advances the approved restock tasks of its medicines. */
@Service
public class PurchaseOrderService {

    public record Detail(PurchaseOrder order, List<PurchaseOrderItem> items) { }

    private final PurchaseOrderRepository orders;
    private final PurchaseOrderItemRepository items;
    private final SupplierRepository suppliers;
    private final MedicineRepository medicines;
    private final SequenceService sequences;
    private final RestockService restock;
    private final TransactionalExecutor tx;
    private final MongoTemplate mongo;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    public PurchaseOrderService(PurchaseOrderRepository orders, PurchaseOrderItemRepository items,
                                SupplierRepository suppliers, MedicineRepository medicines, SequenceService sequences,
                                RestockService restock, TransactionalExecutor tx, MongoTemplate mongo,
                                NotificationService notifications, AuditService audit, Clock clock) {
        this.orders = orders;
        this.items = items;
        this.suppliers = suppliers;
        this.medicines = medicines;
        this.sequences = sequences;
        this.restock = restock;
        this.tx = tx;
        this.mongo = mongo;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    public Detail create(PurchaseOrderRequest r) {
        Supplier sup = suppliers.findById(r.supplierId()).orElseThrow(() -> ApiException.badRequest("Unknown supplier: " + r.supplierId()));
        if (!sup.active) {
            throw ApiException.unprocessable("SUPPLIER_INACTIVE", "Supplier is inactive: " + sup.name);
        }
        Set<String> seen = new HashSet<>();
        List<PurchaseOrderItem> lines = new ArrayList<>();
        for (PurchaseOrderRequest.Item i : r.items()) {
            if (!seen.add(i.medicineId())) {
                throw ApiException.badRequest("Duplicate medicine in order: " + i.medicineId());
            }
            Medicine m = medicines.findById(i.medicineId()).orElseThrow(() -> ApiException.badRequest("Unknown medicine: " + i.medicineId()));
            if (!m.active) {
                throw ApiException.unprocessable("MEDICINE_INACTIVE", "Medicine is inactive: " + m.name);
            }
            PurchaseOrderItem it = new PurchaseOrderItem();
            it.medicineId = m.id;
            it.medicineName = m.name;
            it.quantityOrdered = i.quantity();
            it.unitCost = i.unitCost() > 0 ? i.unitCost() : m.unitCost;
            lines.add(it);
        }
        if (r.taskId() != null && !r.taskId().isBlank()) {
            ReorderTask t = restock.get(r.taskId());
            if (t.status != com.smartmed.restock.TaskStatus.APPROVED) {
                throw ApiException.unprocessable("TASK_NOT_APPROVED", "Restock task must be APPROVED before ordering (is " + t.status + ")");
            }
        }
        LocalDate today = LocalDate.now(clock);
        PurchaseOrder po = new PurchaseOrder();
        po.poNumber = "PO-" + today.format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + String.format("%04d", sequences.next("po-" + today));
        po.supplierId = sup.id;
        po.supplierName = sup.name;
        po.taskId = blankToNull(r.taskId());
        po.createdBy = CurrentUser.orSystem().username();
        po.createdAt = Instant.now(clock);
        po.updatedAt = po.createdAt;
        po.expectedDate = r.expectedDate() != null ? r.expectedDate() : today.plusDays(Math.max(1, sup.leadTimeDays));
        po.notes = r.notes();
        po.itemCount = lines.size();
        po.totalQuantity = lines.stream().mapToLong(l -> l.quantityOrdered).sum();
        PurchaseOrder saved = tx.execute(() -> {
            PurchaseOrder p = orders.insert(po);
            lines.forEach(l -> l.purchaseOrderId = p.id);
            items.insert(lines);
            return p;
        });
        // link approved tasks (explicit task + any approved task of the ordered medicines)
        Set<String> linked = new HashSet<>();
        if (saved.taskId != null) {
            restock.markOrdered(saved.taskId, saved.id);
            linked.add(saved.taskId);
        }
        for (ReorderTask t : restock.approvedFor(seen)) {
            if (linked.add(t.id)) {
                restock.markOrdered(t.id, saved.id);
                if (saved.taskId == null) {
                    mongo.updateFirst(Query.query(Criteria.where("_id").is(saved.id)), new Update().set("taskId", t.id),
                            PurchaseOrder.class);
                }
            }
        }
        audit.log("PROCUREMENT", "PO_CREATED", "PurchaseOrder", saved.id, null, null,
                Map.of("poNumber", saved.poNumber, "supplier", sup.name, "items", saved.itemCount,
                        "totalQuantity", saved.totalQuantity));
        notifications.publishToManagers("PROCUREMENT", "INFO", "Purchase order " + saved.poNumber,
                saved.itemCount + " item(s) ordered from " + sup.name, Map.of("purchaseOrderId", saved.id));
        return get(saved.id);
    }

    public Detail get(String id) {
        PurchaseOrder po = orders.findById(id).orElseThrow(() -> ApiException.notFound("Purchase order", id));
        return new Detail(po, items.findByPurchaseOrderId(id));
    }

    public Page<PurchaseOrder> search(String status, String supplierId, Pageable pageable) {
        Document f = new Document();
        if (status != null && !status.isBlank()) {
            f.append("status", status.toUpperCase());
        }
        if (supplierId != null && !supplierId.isBlank()) {
            f.append("supplierId", supplierId);
        }
        return Pages.find(mongo, f, pageable, PurchaseOrder.class);
    }

    /** CREATED -> SENT (handed to the supplier). */
    public Detail send(String id) {
        PurchaseOrder po = orders.findById(id).orElseThrow(() -> ApiException.notFound("Purchase order", id));
        if (po.status != PoStatus.CREATED) {
            throw ApiException.conflict("INVALID_STATE", "Only a CREATED order can be sent (is " + po.status + ")");
        }
        po.status = PoStatus.SENT;
        po.updatedAt = Instant.now(clock);
        orders.save(po);
        audit.log("PROCUREMENT", "PO_SENT", "PurchaseOrder", id, null, null, Map.of("poNumber", po.poNumber));
        return get(id);
    }

    public Detail cancel(String id) {
        PurchaseOrder po = orders.findById(id).orElseThrow(() -> ApiException.notFound("Purchase order", id));
        if (po.status == PoStatus.RECEIVED || po.status == PoStatus.CANCELLED || po.receivedQuantity > 0) {
            throw ApiException.conflict("INVALID_STATE", "Order cannot be cancelled (status " + po.status
                    + ", received " + po.receivedQuantity + ")");
        }
        po.status = PoStatus.CANCELLED;
        po.updatedAt = Instant.now(clock);
        orders.save(po);
        restock.releaseOrdered(id);
        audit.log("PROCUREMENT", "PO_CANCELLED", "PurchaseOrder", id, null, null, Map.of("poNumber", po.poNumber));
        return get(id);
    }

    /**
     * Records {@code qty} received against an order line (never beyond the ordered quantity).
     * The guard is part of the atomic update filter, so two simultaneous receipts cannot over-receive.
     */
    public void applyReceived(String purchaseOrderId, String medicineId, long qty) {
        PurchaseOrderItem it = items.findByPurchaseOrderId(purchaseOrderId).stream()
                .filter(x -> x.medicineId.equals(medicineId)).findFirst()
                .orElseThrow(() -> ApiException.badRequest("Medicine " + medicineId + " is not on this order"));
        Query q = Query.query(Criteria.where("_id").is(it.id).and("quantityReceived").lte(it.quantityOrdered - qty));
        if (mongo.updateFirst(q, new Update().inc("quantityReceived", qty), PurchaseOrderItem.class).getModifiedCount() == 0) {
            throw ApiException.unprocessable("OVER_RECEIPT", "Receiving " + qty + " would exceed the ordered quantity for "
                    + it.medicineName);
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(purchaseOrderId)),
                new Update().inc("receivedQuantity", qty).set("updatedAt", Instant.now(clock)), PurchaseOrder.class);
    }

    /** Recomputes the order status from its lines; fulfils the linked restock tasks when complete. */
    public PurchaseOrder refreshStatus(String purchaseOrderId) {
        List<PurchaseOrderItem> lines = items.findByPurchaseOrderId(purchaseOrderId);
        boolean all = lines.stream().allMatch(l -> l.quantityReceived >= l.quantityOrdered);
        boolean any = lines.stream().anyMatch(l -> l.quantityReceived > 0);
        PoStatus st = all ? PoStatus.RECEIVED : any ? PoStatus.PARTIALLY_RECEIVED : null;
        if (st != null) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(purchaseOrderId)),
                    new Update().set("status", st).set("updatedAt", Instant.now(clock)), PurchaseOrder.class);
            if (st == PoStatus.RECEIVED) {
                restock.markFulfilled(purchaseOrderId);
            }
        }
        return orders.findById(purchaseOrderId).orElseThrow();
    }

    public PurchaseOrder order(String id) {
        return orders.findById(id).orElseThrow(() -> ApiException.notFound("Purchase order", id));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
