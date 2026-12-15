package com.smartmed.restock;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.config.AppProperties;
import com.smartmed.engine.daa.priority.PriorityBreakdown;
import com.smartmed.engine.daa.priority.PriorityCalculator;
import com.smartmed.engine.daa.scheduler.HeapSnapshot;
import com.smartmed.engine.daa.scheduler.HeapSnapshot.RestockTaskNodeView;
import com.smartmed.engine.daa.scheduler.RestockPriorityScheduler;
import com.smartmed.engine.daa.scheduler.RestockTaskNode;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.repository.ReorderTaskRepository;
import com.smartmed.engine.web.notification.NotificationService;
import com.smartmed.inventory.PriorityInputsFactory;
import com.smartmed.inventory.PriorityInputsFactory.StockPosition;
import com.smartmed.medicine.Medicine;
import com.smartmed.security.AuthUser;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Restock task lifecycle on top of E2: tasks are persisted in REORDER_TASKS and the OPEN ones are mirrored in the
 * Indexed Max-Heap ({@link RestockPriorityScheduler}), which decides which request is served first.
 * All mutating operations are serialised by this service's monitor, so DB and heap never diverge.
 */
@Service
public class RestockService {

    private static final Logger LOG = LoggerFactory.getLogger(RestockService.class);

    public record EmergencyRequest(@NotBlank String medicineId,
                                   @NotBlank @Size(min = 10, max = 300) String reason,
                                   @DecimalMin("1") @DecimalMax("100000") Double overrideScore) { }

    public record DecisionRequest(@Size(max = 300) String note) { }

    private final RestockPriorityScheduler scheduler;
    private final PriorityCalculator calculator;
    private final ReorderTaskRepository tasks;
    private final MedicineRepository medicines;
    private final MongoTemplate mongo;
    private final PriorityInputsFactory inputs;
    private final NotificationService notifications;
    private final AuditService audit;
    private final AppProperties props;
    private final Clock clock;

    public RestockService(RestockPriorityScheduler scheduler, PriorityCalculator calculator, ReorderTaskRepository tasks,
                          MedicineRepository medicines, MongoTemplate mongo, PriorityInputsFactory inputs,
                          NotificationService notifications, AuditService audit, AppProperties props, Clock clock) {
        this.scheduler = scheduler;
        this.calculator = calculator;
        this.tasks = tasks;
        this.medicines = medicines;
        this.mongo = mongo;
        this.inputs = inputs;
        this.notifications = notifications;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ heap persistence / reconstruction

    /** Rebuilds the in-memory heap from the persisted OPEN tasks (start-up recovery). O(n). */
    public synchronized int rebuildHeap() {
        List<RestockTaskNode> nodes = new ArrayList<>();
        for (ReorderTask t : tasks.findByStatus(TaskStatus.OPEN)) {
            nodes.add(toNode(t));
        }
        scheduler.rebuild(nodes);
        LOG.info("Restock heap rebuilt from {} persisted OPEN tasks", nodes.size());
        return nodes.size();
    }

    private RestockTaskNode toNode(ReorderTask t) {
        PriorityBreakdown b = new PriorityBreakdown(t.stockUrgency, t.consumptionUrgency, t.criticalityFactor,
                t.expiryRisk, calculator.weights(), t.computedScore);
        RestockTaskNode n = new RestockTaskNode(t.id, t.medicineId, t.medicineName,
                t.createdAt == null ? 0 : t.createdAt.toEpochMilli(), t.computedScore, b);
        if (t.emergency) {
            n.setEmergency(true, t.manualOverride, t.emergencyReason, t.emergencyBy);
        }
        return n;
    }

    // ------------------------------------------------------------------ automatic tasks (from the inventory monitor)

    /** Creates the restock task for a medicine, or recalculates its priority if one is already OPEN. */
    public synchronized Optional<ReorderTask> openOrUpdate(Medicine med, StockPosition pos, String trigger) {
        PriorityBreakdown b = calculator.calculate(pos.inputs());
        Optional<ReorderTask> active = tasks.findFirstByMedicineIdAndStatusIn(med.id,
                EnumSet.of(TaskStatus.OPEN, TaskStatus.APPROVED, TaskStatus.ORDERED));
        if (active.isPresent()) {
            ReorderTask t = active.get();
            if (t.status == TaskStatus.OPEN) {
                refresh(t, med, pos, b);
            }
            return active;
        }
        if (recentlyRejected(med.id)) {
            return Optional.empty();
        }
        ReorderTask t = newTask(med, pos, b, trigger);
        try {
            t = tasks.insert(t);
        } catch (DuplicateKeyException race) {
            return tasks.findFirstByMedicineIdAndStatusIn(med.id,
                    EnumSet.of(TaskStatus.OPEN, TaskStatus.APPROVED, TaskStatus.ORDERED));
        }
        scheduler.insert(toNode(t));
        audit.log("RESTOCK", "TASK_CREATED", "ReorderTask", t.id, med.id, med.name,
                Map.of("score", t.priorityScore, "trigger", trigger));
        if (b.score() >= 70) {
            notifications.publishToManagers("RESTOCK_URGENT", "CRITICAL", "Urgent restock: " + med.name,
                    "Priority " + b.score() + " - " + trigger, Map.of("taskId", t.id, "medicineId", med.id));
        }
        return Optional.of(t);
    }

    private boolean recentlyRejected(String medicineId) {
        return tasks.findFirstByMedicineIdAndStatusOrderByDecidedAtDesc(medicineId, TaskStatus.REJECTED)
                .map(r -> r.decidedAt != null && r.decidedAt.isAfter(
                        Instant.now(clock).minus(Duration.ofHours(props.restock().rejectionCooldownHours()))))
                .orElse(false);
    }

    private ReorderTask newTask(Medicine med, StockPosition pos, PriorityBreakdown b, String trigger) {
        ReorderTask t = new ReorderTask();
        t.activeKey = med.id;
        t.medicineId = med.id;
        t.medicineName = med.name;
        t.status = TaskStatus.OPEN;
        t.trigger = trigger;
        t.demo = med.demo;
        t.createdAt = Instant.now(clock);
        t.updatedAt = t.createdAt;
        fill(t, med, pos, b);
        t.priorityScore = b.score();
        return t;
    }

    private void fill(ReorderTask t, Medicine med, StockPosition pos, PriorityBreakdown b) {
        t.computedScore = b.score();
        t.stockUrgency = b.stockUrgency();
        t.consumptionUrgency = b.consumptionUrgency();
        t.criticalityFactor = b.criticality();
        t.expiryRisk = b.expiryRisk();
        t.currentStock = pos.usable();
        t.reorderLevel = med.reorderLevel;
        t.suggestedQuantity = suggestedQuantity(med, pos);
    }

    /** Order enough to reach max(multiplier x reorder level, days-of-cover x daily consumption). */
    long suggestedQuantity(Medicine med, StockPosition pos) {
        double byLevel = Math.ceil(med.reorderLevel * props.restock().targetStockMultiplier());
        double byDemand = Math.ceil(med.avgDailyConsumption * props.restock().targetDaysOfCover());
        return Math.max(1L, (long) Math.max(byLevel, byDemand) - pos.effective());
    }

    private void refresh(ReorderTask t, Medicine med, StockPosition pos, PriorityBreakdown b) {
        Optional<RestockTaskNodeView> v = scheduler.recalculate(t.id, b.score(), b);
        if (v.isEmpty()) {                                              // heap lost it - self-heal
            fill(t, med, pos, b);
            scheduler.insert(toNode(t));
            v = scheduler.get(t.id);
        }
        double eff = v.map(RestockTaskNodeView::priority).orElse(b.score());
        Update u = new Update().set("computedScore", b.score()).set("priorityScore", eff)
                .set("stockUrgency", b.stockUrgency()).set("consumptionUrgency", b.consumptionUrgency())
                .set("criticalityFactor", b.criticality()).set("expiryRisk", b.expiryRisk())
                .set("currentStock", pos.usable()).set("reorderLevel", med.reorderLevel)
                .set("suggestedQuantity", suggestedQuantity(med, pos)).set("updatedAt", Instant.now(clock));
        mongo.updateFirst(Query.query(Criteria.where("_id").is(t.id).and("status").is(TaskStatus.OPEN)), u,
                ReorderTask.class);
    }

    /** Cancels an OPEN (not yet approved, non-emergency) task once the stock has recovered. */
    public synchronized void cancelIfRecovered(String medicineId, String reason) {
        tasks.findFirstByMedicineIdAndStatusIn(medicineId, EnumSet.of(TaskStatus.OPEN)).ifPresent(t -> {
            if (t.emergency) {
                return;
            }
            t.status = TaskStatus.CANCELLED;
            t.activeKey = null;
            t.decisionNote = reason;
            t.updatedAt = Instant.now(clock);
            tasks.save(t);
            scheduler.remove(t.id, "cancelled: " + reason);
            audit.log("RESTOCK", "TASK_CANCELLED", "ReorderTask", t.id, t.medicineId, t.medicineName,
                    Map.of("reason", reason));
        });
    }

    /** Recalculates every OPEN task (e.g. after changing the weights) and restores the heap property. */
    public synchronized int recalculateAllOpen() {
        int n = 0;
        for (ReorderTask t : tasks.findByStatus(TaskStatus.OPEN)) {
            Medicine med = medicines.findById(t.medicineId).orElse(null);
            if (med == null) {
                continue;
            }
            StockPosition pos = inputs.position(med);
            refresh(t, med, pos, calculator.calculate(pos.inputs()));
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ emergency / decisions

    public synchronized ReorderTask emergency(EmergencyRequest r, AuthUser user) {
        Medicine med = medicines.findById(r.medicineId()).orElseThrow(() -> ApiException.notFound("Medicine", r.medicineId()));
        if (!med.active) {
            throw ApiException.unprocessable("MEDICINE_INACTIVE", "Medicine is inactive: " + med.name);
        }
        double override = r.overrideScore() == null ? props.priority().emergencyDefaultScore() : r.overrideScore();
        StockPosition pos = inputs.position(med);
        PriorityBreakdown b = calculator.calculate(pos.inputs());
        Optional<ReorderTask> active = tasks.findFirstByMedicineIdAndStatusIn(med.id,
                EnumSet.of(TaskStatus.OPEN, TaskStatus.APPROVED, TaskStatus.ORDERED));
        ReorderTask t;
        if (active.isPresent()) {
            t = active.get();
            if (t.status != TaskStatus.OPEN) {
                throw ApiException.conflict("ALREADY_" + t.status,
                        "A restock for " + med.name + " is already " + t.status + " - emergency override not needed");
            }
        } else {
            t = tasks.insert(newTask(med, pos, b, "Emergency request"));
            scheduler.insert(toNode(t));
        }
        Optional<RestockTaskNodeView> v = scheduler.markEmergency(t.id, override, r.reason().trim(), user.username());
        if (v.isEmpty()) {
            scheduler.insert(toNode(t));
            v = scheduler.markEmergency(t.id, override, r.reason().trim(), user.username());
        }
        t.emergency = true;
        t.manualOverride = override;
        t.emergencyReason = r.reason().trim();
        t.emergencyBy = user.username();
        t.priorityScore = v.map(RestockTaskNodeView::priority).orElse(override);
        t.updatedAt = Instant.now(clock);
        t = tasks.save(t);
        audit.log("RESTOCK", "EMERGENCY_RESTOCK", "ReorderTask", t.id, med.id, med.name,
                Map.of("override", override, "reason", t.emergencyReason));
        notifications.publishToManagers("RESTOCK_URGENT", "CRITICAL", "EMERGENCY restock: " + med.name,
                user.username() + ": " + t.emergencyReason, Map.of("taskId", t.id, "medicineId", med.id));
        return t;
    }

    public synchronized ReorderTask approve(String id, String note, AuthUser user) {
        return decide(id, TaskStatus.APPROVED, note, user);
    }

    public synchronized ReorderTask reject(String id, String note, AuthUser user) {
        if (note == null || note.isBlank()) {
            throw ApiException.badRequest("A reason is required to reject a restock request");
        }
        return decide(id, TaskStatus.REJECTED, note, user);
    }

    private ReorderTask decide(String id, TaskStatus target, String note, AuthUser user) {
        ReorderTask t = tasks.findById(id).orElseThrow(() -> ApiException.notFound("Restock task", id));
        if (t.status != TaskStatus.OPEN) {
            throw ApiException.conflict("NOT_OPEN", "Task is already " + t.status);
        }
        t.status = target;
        t.decidedBy = user.username();
        t.decidedAt = Instant.now(clock);
        t.decisionNote = note;
        t.updatedAt = t.decidedAt;
        if (target == TaskStatus.REJECTED) {
            t.activeKey = null;
        }
        ReorderTask saved = tasks.save(t);                                // @Version -> 409 on concurrent decision
        // Serving the highest-priority request is a genuine extractMax; any other decision deletes by id.
        boolean top = scheduler.peekHighest().map(v -> v.taskId().equals(id)).orElse(false);
        if (top) {
            scheduler.extractHighest();
        } else {
            scheduler.remove(id, target.name().toLowerCase());
        }
        audit.log("RESTOCK", "TASK_" + target.name(), "ReorderTask", id, t.medicineId, t.medicineName,
                Map.of("note", note == null ? "" : note, "score", t.priorityScore));
        notifications.publishToManagers("RESTOCK_DECISION", target == TaskStatus.APPROVED ? "INFO" : "WARNING",
                "Restock " + target.name().toLowerCase() + ": " + t.medicineName,
                user.username() + (note == null || note.isBlank() ? "" : " - " + note),
                Map.of("taskId", id, "medicineId", t.medicineId));
        return saved;
    }

    public synchronized void markOrdered(String taskId, String purchaseOrderId) {
        tasks.findById(taskId).ifPresent(t -> {
            if (t.status == TaskStatus.APPROVED) {
                t.status = TaskStatus.ORDERED;
                t.purchaseOrderId = purchaseOrderId;
                t.updatedAt = Instant.now(clock);
                tasks.save(t);
            }
        });
    }

    public synchronized void markFulfilled(String purchaseOrderId) {
        for (ReorderTask t : tasks.findByPurchaseOrderId(purchaseOrderId)) {
            if (t.status == TaskStatus.ORDERED) {
                t.status = TaskStatus.FULFILLED;
                t.activeKey = null;
                t.updatedAt = Instant.now(clock);
                tasks.save(t);
                audit.log("RESTOCK", "TASK_FULFILLED", "ReorderTask", t.id, t.medicineId, t.medicineName,
                        Map.of("purchaseOrderId", purchaseOrderId));
            }
        }
    }

    /** A cancelled purchase order releases its tasks back to APPROVED so a new order can be placed. */
    public synchronized void releaseOrdered(String purchaseOrderId) {
        for (ReorderTask t : tasks.findByPurchaseOrderId(purchaseOrderId)) {
            if (t.status == TaskStatus.ORDERED) {
                t.status = TaskStatus.APPROVED;
                t.purchaseOrderId = null;
                t.updatedAt = Instant.now(clock);
                tasks.save(t);
            }
        }
    }

    public synchronized List<ReorderTask> approvedFor(java.util.Collection<String> medicineIds) {
        return tasks.findByStatus(TaskStatus.APPROVED).stream().filter(t -> medicineIds.contains(t.medicineId)).toList();
    }

    // ------------------------------------------------------------------ queries

    public ReorderTask get(String id) {
        return tasks.findById(id).orElseThrow(() -> ApiException.notFound("Restock task", id));
    }

    public Page<ReorderTask> list(TaskStatus status, Pageable pageable) {
        Document f = new Document();
        if (status != null) {
            f.append("status", status.name());
        }
        return com.smartmed.engine.database.service.Pages.find(mongo, f, pageable, ReorderTask.class);
    }

    /** OPEN tasks in the order the heap would serve them (highest priority first). */
    public List<ReorderTask> priorityQueue() {
        List<RestockTaskNodeView> sorted = scheduler.sorted();
        Map<String, ReorderTask> byId = new java.util.HashMap<>();
        tasks.findAllById(sorted.stream().map(RestockTaskNodeView::taskId).toList()).forEach(t -> byId.put(t.id, t));
        List<ReorderTask> out = new ArrayList<>();
        for (RestockTaskNodeView v : sorted) {
            ReorderTask t = byId.get(v.taskId());
            if (t != null) {
                out.add(t);
            }
        }
        return out;
    }

    public HeapSnapshot heap() {
        return scheduler.snapshot();
    }
}
