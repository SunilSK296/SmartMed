package com.smartmed.inventory;

import com.smartmed.audit.AuditService;
import com.smartmed.batch.StockBatch;
import com.smartmed.config.AppProperties;
import com.smartmed.engine.daa.priority.PriorityCalculator;
import com.smartmed.engine.database.service.Aggs;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.web.notification.NotificationService;
import com.smartmed.inventory.PriorityInputsFactory.StockPosition;
import com.smartmed.medicine.Medicine;
import com.smartmed.restock.RestockService;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Stock monitoring (FR-11, FR-12, FR-10 write-offs): evaluates reorder / critical levels and expiry for a
 * medicine, maintains LOW_STOCK_ALERTS, raises notifications and feeds the restock priority queue.
 * Evaluations triggered by stock events run on one background thread and are coalesced per medicine.
 */
@Service
public class InventoryMonitorService {

    private static final Logger LOG = LoggerFactory.getLogger(InventoryMonitorService.class);

    private final MongoTemplate mongo;
    private final PriorityInputsFactory factory;
    private final RestockService restock;
    private final NotificationService notifications;
    private final StockEventService events;
    private final AuditService audit;
    private final AppProperties props;
    private final Clock clock;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "smartmed-inventory-monitor");
        t.setDaemon(true);
        return t;
    });
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final Object[] stripes = new Object[64];

    public InventoryMonitorService(MongoTemplate mongo, PriorityInputsFactory factory, RestockService restock,
                                   NotificationService notifications, StockEventService events, AuditService audit,
                                   AppProperties props, Clock clock) {
        this.mongo = mongo;
        this.factory = factory;
        this.restock = restock;
        this.notifications = notifications;
        this.events = events;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
        for (int i = 0; i < stripes.length; i++) {
            stripes[i] = new Object();
        }
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    /** Asynchronous, coalesced re-evaluation (called after every stock event). */
    public void scheduleEvaluate(String medicineId) {
        if (pending.add(medicineId)) {
            try {
                executor.submit(() -> {
                    pending.remove(medicineId);
                    try {
                        evaluate(medicineId);
                    } catch (RuntimeException e) {
                        LOG.warn("Inventory evaluation of {} failed: {}", medicineId, e.getMessage());
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException e) {
                pending.remove(medicineId);
            }
        }
    }

    public void evaluateAll() {
        int page = 0;
        List<Medicine> batch;
        do {
            batch = mongo.find(new Query().with(PageRequest.of(page++, 500, Sort.by("_id"))), Medicine.class);
            batch.forEach(m -> evaluate(m.id));
        } while (batch.size() == 500);
    }

    /** Synchronous evaluation of one medicine. */
    public void evaluate(String medicineId) {
        synchronized (stripes[Math.floorMod(medicineId.hashCode(), stripes.length)]) {
            Medicine med = mongo.findById(medicineId, Medicine.class);
            if (med == null || !med.active) {
                resolveAll(medicineId);
                return;
            }
            updateConsumptionRate(med);
            StockPosition pos = factory.position(med);
            LocalDate today = LocalDate.now(clock);
            Set<String> keep = new HashSet<>();

            long usable = pos.usable();
            if (usable <= med.criticalLevel) {
                String key = key(med.id, AlertType.CRITICAL_STOCK, null);
                keep.add(key);
                if (open(key, med, AlertType.CRITICAL_STOCK, usable, med.criticalLevel, null, null,
                        "Critical stock: " + usable + " " + unit(med) + " left (critical level " + med.criticalLevel + ")")) {
                    notifications.publishToManagers("CRITICAL_STOCK", "CRITICAL", "Critical stock: " + med.name,
                            usable + " " + unit(med) + " left (critical level " + med.criticalLevel + ")",
                            Map.of("medicineId", med.id));
                }
            } else if (usable <= med.reorderLevel) {
                String key = key(med.id, AlertType.LOW_STOCK, null);
                keep.add(key);
                open(key, med, AlertType.LOW_STOCK, usable, med.reorderLevel, null, null,
                        "Low stock: " + usable + " " + unit(med) + " left (reorder level " + med.reorderLevel + ")");
            }
            for (StockBatch b : pos.batches()) {
                long days = ChronoUnit.DAYS.between(today, b.expiryDate);
                if (days < 0) {
                    String key = key(med.id, AlertType.EXPIRED, b.id);
                    keep.add(key);
                    if (open(key, med, AlertType.EXPIRED, b.quantity, 0, b, days,
                            "Batch " + b.batchNumber + " expired on " + b.expiryDate + " (" + b.quantity + " units)")) {
                        notifications.publishToManagers("EXPIRY", "WARNING", "Expired batch: " + med.name,
                                "Batch " + b.batchNumber + ", " + b.quantity + " units", Map.of("medicineId", med.id));
                    }
                } else if (days <= PriorityCalculator.EXPIRY_WINDOW_DAYS) {
                    String key = key(med.id, AlertType.EXPIRY_SOON, b.id);
                    keep.add(key);
                    if (open(key, med, AlertType.EXPIRY_SOON, b.quantity, 0, b, days,
                            "Batch " + b.batchNumber + " expires in " + days + " days (" + b.quantity + " units)")) {
                        notifications.publishToManagers("EXPIRY", "WARNING", "Expiring soon: " + med.name,
                                "Batch " + b.batchNumber + " expires in " + days + " days", Map.of("medicineId", med.id));
                    }
                }
            }
            resolveExcept(med.id, keep);

            if (pos.effective() <= med.reorderLevel) {
                String trigger = usable <= med.reorderLevel
                        ? "Stock " + usable + " at or below reorder level " + med.reorderLevel
                        : "Only " + pos.effective() + " units will remain after " + pos.expiringSoon()
                        + " units expire within 30 days (reorder level " + med.reorderLevel + ")";
                restock.openOrUpdate(med, pos, trigger);
            } else {
                restock.cancelIfRecovered(med.id, "Stock recovered above reorder level");
            }
        }
    }

    private static String unit(Medicine m) {
        return m.unit == null ? "units" : m.unit;
    }

    private static String key(String medicineId, AlertType type, String batchId) {
        return medicineId + "|" + type + "|" + (batchId == null ? "-" : batchId);
    }

    /** @return true if a new alert was created, false if an open one already existed (it is refreshed). */
    private boolean open(String key, Medicine med, AlertType type, long qty, long threshold, StockBatch b, Long days,
                         String message) {
        LowStockAlert a = new LowStockAlert();
        a.openKey = key;
        a.medicineId = med.id;
        a.medicineName = med.name;
        a.type = type;
        a.currentQuantity = qty;
        a.threshold = threshold;
        a.message = message;
        a.createdAt = Instant.now(clock);
        if (b != null) {
            a.batchId = b.id;
            a.batchNumber = b.batchNumber;
            a.expiryDate = b.expiryDate;
            a.daysToExpiry = days;
        }
        try {
            mongo.insert(a);
            return true;
        } catch (DuplicateKeyException exists) {
            mongo.updateFirst(Query.query(Criteria.where("openKey").is(key)),
                    new Update().set("currentQuantity", qty).set("message", message).set("daysToExpiry", days),
                    LowStockAlert.class);
            return false;
        }
    }

    private void resolveAll(String medicineId) {
        resolveExcept(medicineId, Set.of());
        restock.cancelIfRecovered(medicineId, "Medicine inactive or removed");
    }

    private void resolveExcept(String medicineId, Set<String> keep) {
        for (LowStockAlert a : mongo.find(Query.query(Criteria.where("medicineId").is(medicineId).and("status").is("OPEN")),
                LowStockAlert.class)) {
            if (a.openKey == null || !keep.contains(a.openKey)) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(a.id)),
                        new Update().set("status", "RESOLVED").set("resolvedAt", Instant.now(clock)).unset("openKey"),
                        LowStockAlert.class);
            }
        }
    }

    /** Average daily consumption over the configured window, stored on the medicine (no version bump). */
    private void updateConsumptionRate(Medicine med) {
        int days = props.monitor().consumptionWindowDays();
        Date from = Date.from(Instant.now(clock).minus(days, ChronoUnit.DAYS));
        List<Document> res = Aggs.run(mongo, "consumption_log", List.of(
                new Document("$match", new Document("medicineId", med.id).append("consumedAt", new Document("$gte", from))),
                new Document("$group", new Document("_id", null).append("total", new Document("$sum", "$quantity")))));
        double rate = res.isEmpty() ? 0.0 : Aggs.asLong(res.get(0).get("total")) / (double) days;
        if (Math.abs(rate - med.avgDailyConsumption) > 1e-9) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(med.id)), new Update().set("avgDailyConsumption", rate),
                    Medicine.class);
            med.avgDailyConsumption = rate;
        }
    }

    // ------------------------------------------------------------------ expiry sweep (FR-10)

    @Scheduled(cron = "${smartmed.monitor.expiry-sweep-cron:0 0 * * * *}")
    public void scheduledSweep() {
        try {
            sweepExpired();
        } catch (RuntimeException e) {
            LOG.warn("Expiry sweep failed: {}", e.getMessage());
        }
    }

    /**
     * Writes off every expired batch that still holds stock, using idempotent WRITE_OFF events
     * ({@code expiry-writeoff-<batch>-<date>}), then re-evaluates the affected medicines.
     * @return the number of write-off events submitted
     */
    public int sweepExpired() {
        LocalDate today = LocalDate.now(clock);
        List<StockBatch> expired = mongo.find(Query.query(Criteria.where("quantity").gt(0)
                .and("expiryDate").lt(today)).limit(1000), StockBatch.class);
        int n = 0;
        for (StockBatch b : expired) {
            StockEvent ev = StockEvent.builder("expiry-writeoff-" + b.id + "-" + today, StockEventType.WRITE_OFF,
                            b.medicineId, b.quantity).batchId(b.id).user("system", "system")
                    .reason("EXPIRED " + b.expiryDate).build();
            events.submit(ev, false);
            n++;
        }
        if (n > 0) {
            audit.log("SYSTEM", "EXPIRY_SWEEP", "StockBatch", null, null, null, Map.of("batches", n));
        }
        return n;
    }
}
