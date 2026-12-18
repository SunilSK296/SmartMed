package com.smartmed.stockreceipt;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.StockReceiptRepository;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.database.service.SequenceService;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.web.notification.NotificationService;
import com.smartmed.inventory.StockEventService;
import com.smartmed.purchaseorder.PoStatus;
import com.smartmed.purchaseorder.PurchaseOrder;
import com.smartmed.purchaseorder.PurchaseOrderItem;
import com.smartmed.purchaseorder.PurchaseOrderService;
import com.smartmed.security.AuthUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

/**
 * Stock receipt (FR-17): each delivered line becomes a RECEIPT event of the concurrency engine (so it is
 * queued, locked, idempotent and audited like every other stock change) and a STOCK_RECEIPTS record.
 */
@Service
public class StockReceiptService {

    private final PurchaseOrderService orders;
    private final StockEventService events;
    private final StockReceiptRepository receipts;
    private final SequenceService sequences;
    private final NotificationService notifications;
    private final AuditService audit;
    private final MongoTemplate mongo;
    private final Clock clock;

    public StockReceiptService(PurchaseOrderService orders, StockEventService events, StockReceiptRepository receipts,
                               SequenceService sequences, NotificationService notifications, AuditService audit,
                               MongoTemplate mongo, Clock clock) {
        this.orders = orders;
        this.events = events;
        this.receipts = receipts;
        this.sequences = sequences;
        this.notifications = notifications;
        this.audit = audit;
        this.mongo = mongo;
        this.clock = clock;
    }

    public List<StockReceipt> receive(StockReceiptRequest r, AuthUser user) {
        PurchaseOrder po = orders.order(r.purchaseOrderId());
        String base = r.idempotencyKey() == null || r.idempotencyKey().isBlank() ? UUID.randomUUID().toString()
                : r.idempotencyKey().trim();
        // Check idempotent replay first so retrying the final receipt on an already-RECEIVED order still succeeds.
        boolean hasExplicitKey = r.idempotencyKey() != null && !r.idempotencyKey().isBlank();
        if (hasExplicitKey && !r.lines().isEmpty()) {
            List<StockReceipt> replayed = new ArrayList<>();
            boolean allPresent = true;
            for (StockReceiptRequest.Line l : r.lines()) {
                var existing = receipts.findByEventId(eventId(base, l));
                if (existing.isPresent()) {
                    replayed.add(existing.get());
                } else {
                    allPresent = false;
                    break;
                }
            }
            if (allPresent) {
                return replayed;
            }
        }
        if (po.status == PoStatus.CANCELLED || po.status == PoStatus.RECEIVED) {
            throw ApiException.conflict("INVALID_STATE", "Order " + po.poNumber + " is " + po.status);
        }
        List<PurchaseOrderItem> items = orders.get(po.id).items();
        // validate every line before touching stock (all-or-nothing validation), summing multi-batch lines per medicine
        Map<String, Long> pendingByMedicine = new java.util.HashMap<>();
        for (StockReceiptRequest.Line l : r.lines()) {
            PurchaseOrderItem it = items.stream().filter(x -> x.medicineId.equals(l.medicineId())).findFirst()
                    .orElseThrow(() -> ApiException.badRequest("Medicine " + l.medicineId() + " is not on order " + po.poNumber));
            if (receipts.findByEventId(eventId(base, l)).isPresent()) {
                continue;
            }
            long cumulative = pendingByMedicine.merge(l.medicineId(), l.quantity(), Long::sum);
            if (it.quantityReceived + cumulative > it.quantityOrdered) {
                throw ApiException.unprocessable("OVER_RECEIPT", "Only " + (it.quantityOrdered - it.quantityReceived)
                        + " units of " + it.medicineName + " are still expected");
            }
        }
        List<StockReceipt> out = new ArrayList<>();
        for (StockReceiptRequest.Line l : r.lines()) {
            String eventId = eventId(base, l);
            var existing = receipts.findByEventId(eventId);
            if (existing.isPresent()) {                                   // idempotent retry
                out.add(existing.get());
                continue;
            }
            StockEvent ev = StockEvent.builder(eventId, StockEventType.RECEIPT, l.medicineId(), l.quantity())
                    .batchNumber(l.batchNumber().trim()).expiryDate(l.expiryDate()).supplierId(po.supplierId)
                    .reference(po.poNumber).user(user.id(), user.username()).reason("Receipt for " + po.poNumber).build();
            StockEventService.Outcome o = events.submit(ev, true);
            StockEventService.throwIfFailed(o.result());
            if (!o.finished()) {
                throw ApiException.unavailable("PENDING", "Receipt still processing; retry with the same idempotencyKey");
            }
            PurchaseOrderItem it = items.stream().filter(x -> x.medicineId.equals(l.medicineId())).findFirst().orElseThrow();
            StockReceipt sr = new StockReceipt();
            sr.eventId = eventId;
            sr.purchaseOrderId = po.id;
            sr.poNumber = po.poNumber;
            sr.supplierId = po.supplierId;
            sr.medicineId = l.medicineId();
            sr.medicineName = it.medicineName;
            sr.batchNumber = l.batchNumber().trim();
            sr.quantity = l.quantity();
            sr.expiryDate = l.expiryDate();
            sr.receivedBy = user.username();
            sr.receivedAt = Instant.now(clock);
            LocalDate today = LocalDate.now(clock);
            sr.receiptNumber = "GRN-" + today.format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                    + String.format("%04d", sequences.next("grn-" + today));
            try {
                out.add(receipts.insert(sr));
            } catch (DuplicateKeyException already) {
                out.add(receipts.findByEventId(eventId).orElseThrow());
                continue;                                                  // another request completed it first
            }
            orders.applyReceived(po.id, l.medicineId(), l.quantity());
            audit.log("PROCUREMENT", "RECEIPT_RECORDED", "StockReceipt", sr.id, l.medicineId(), it.medicineName,
                    Map.of("poNumber", po.poNumber, "batch", sr.batchNumber, "quantity", sr.quantity));
        }
        PurchaseOrder updated = orders.refreshStatus(po.id);
        notifications.publishToManagers("PROCUREMENT", "INFO", "Stock received for " + po.poNumber,
                r.lines().size() + " line(s) received - order is now " + updated.status, Map.of("purchaseOrderId", po.id));
        return out;
    }

    private static String eventId(String base, StockReceiptRequest.Line l) {
        return "receipt-" + base + "-" + l.medicineId() + "-" + l.batchNumber().trim();
    }

    public Page<StockReceipt> search(String purchaseOrderId, String medicineId, Pageable pageable) {
        Document f = new Document();
        if (purchaseOrderId != null && !purchaseOrderId.isBlank()) {
            f.append("purchaseOrderId", purchaseOrderId);
        }
        if (medicineId != null && !medicineId.isBlank()) {
            f.append("medicineId", medicineId);
        }
        return Pages.find(mongo, f, pageable, StockReceipt.class);
    }
}
