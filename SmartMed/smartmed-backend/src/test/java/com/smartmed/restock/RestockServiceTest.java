package com.smartmed.restock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.daa.priority.BatchExpiry;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.engine.daa.priority.PriorityCalculator;
import com.smartmed.engine.daa.priority.PriorityInputs;
import com.smartmed.engine.daa.scheduler.RestockPriorityScheduler;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.repository.ReorderTaskRepository;
import com.smartmed.engine.web.notification.NotificationService;
import com.smartmed.inventory.PriorityInputsFactory;
import com.smartmed.inventory.PriorityInputsFactory.StockPosition;
import com.smartmed.medicine.Medicine;
import com.smartmed.security.AuthUser;
import com.smartmed.security.Role;
import com.smartmed.support.TestProps;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;

/** Drives the real Indexed Max-Heap and priority calculator through the restock life-cycle (repositories are faked). */
class RestockServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);
    private final Map<String, ReorderTask> db = new LinkedHashMap<>();
    private final AtomicInteger ids = new AtomicInteger();
    private final AuthUser inventory = new AuthUser("i1", "inventory", "Ravi", Role.INVENTORY_MANAGER);
    private final AuthUser pharmacyMgr = new AuthUser("p1", "manager", "Meera", Role.PHARMACY_MANAGER);

    private RestockPriorityScheduler scheduler;
    private ReorderTaskRepository tasks;
    private MedicineRepository medicines;
    private PriorityInputsFactory inputs;
    private RestockService service;

    @BeforeEach void setUp() {
        scheduler = new RestockPriorityScheduler(clock);
        tasks = mock(ReorderTaskRepository.class);
        medicines = mock(MedicineRepository.class);
        inputs = mock(PriorityInputsFactory.class);
        when(tasks.insert(any(ReorderTask.class))).thenAnswer(i -> {
            ReorderTask t = i.getArgument(0);
            t.id = "t" + ids.incrementAndGet();
            db.put(t.id, t);
            return t;
        });
        when(tasks.save(any(ReorderTask.class))).thenAnswer(i -> {
            ReorderTask t = i.getArgument(0);
            db.put(t.id, t);
            return t;
        });
        when(tasks.findById(anyString())).thenAnswer(i -> Optional.ofNullable(db.get((String) i.getArgument(0))));
        when(tasks.findByStatus(any(TaskStatus.class))).thenAnswer(i -> db.values().stream().filter(t -> t.status == i.getArgument(0)).toList());
        when(tasks.findFirstByMedicineIdAndStatusIn(anyString(), anyCollection())).thenAnswer(i -> {
            Collection<TaskStatus> st = i.getArgument(1);
            return db.values().stream().filter(t -> t.medicineId.equals(i.getArgument(0)) && st.contains(t.status)).findFirst();
        });
        when(tasks.findFirstByMedicineIdAndStatusOrderByDecidedAtDesc(anyString(), any(TaskStatus.class))).thenAnswer(i ->
                db.values().stream().filter(t -> t.medicineId.equals(i.getArgument(0)) && t.status == i.getArgument(1)).findFirst());
        when(tasks.findAllById(any())).thenAnswer(i -> {
            List<ReorderTask> out = new ArrayList<>();
            for (Object id : (Iterable<?>) i.getArgument(0)) {
                if (db.containsKey(id)) out.add(db.get(id));
            }
            return out;
        });
        service = new RestockService(scheduler, new PriorityCalculator(), tasks, medicines, mock(MongoTemplate.class), inputs,
                mock(NotificationService.class), mock(AuditService.class), TestProps.props(), clock);
    }

    private static Medicine med(String id, String name, long reorder, double rate, Criticality c) {
        Medicine m = new Medicine();
        m.id = id;
        m.name = name;
        m.reorderLevel = reorder;
        m.criticalLevel = reorder / 3;
        m.avgDailyConsumption = rate;
        m.criticality = c;
        return m;
    }

    private static StockPosition pos(Medicine m, long stock, int daysToExpiry) {
        return new StockPosition(stock, daysToExpiry <= 30 ? stock : 0, 0, daysToExpiry <= 30 ? 0 : stock,
                new PriorityInputs(stock, m.reorderLevel, m.avgDailyConsumption, m.criticality, List.of(new BatchExpiry(stock, daysToExpiry))), List.of());
    }

    @Test void lowStockCreatesAnOpenTaskInTheHeapOrderedByPriority() {
        Medicine insulin = med("m1", "Insulin", 80, 12, Criticality.CRITICAL);
        Medicine vitamin = med("m2", "Vitamin C", 300, 10, Criticality.LOW);
        service.openOrUpdate(insulin, pos(insulin, 15, 90), "Stock below reorder level");
        service.openOrUpdate(vitamin, pos(vitamin, 250, 200), "Stock below reorder level");
        List<ReorderTask> q = service.priorityQueue();
        assertEquals(List.of("Insulin", "Vitamin C"), q.stream().map(t -> t.medicineName).toList());
        assertTrue(q.get(0).priorityScore > q.get(1).priorityScore);
        assertEquals(TaskStatus.OPEN, q.get(0).status);
        assertEquals("m1", q.get(0).activeKey, "activeKey enforces one active task per medicine");
        assertTrue(service.heap().validHeap());
        assertTrue(q.get(0).suggestedQuantity > 0);
    }

    @Test void secondEvaluationUpdatesThePriorityInsteadOfCreatingADuplicate() {
        Medicine a = med("m1", "A", 100, 10, Criticality.MEDIUM);
        Medicine b = med("m2", "B", 100, 10, Criticality.MEDIUM);
        service.openOrUpdate(a, pos(a, 90, 200), "low");
        service.openOrUpdate(b, pos(b, 80, 200), "low");
        assertEquals("B", service.priorityQueue().get(0).medicineName);
        service.openOrUpdate(a, pos(a, 5, 200), "lower now");            // A gets much more urgent
        assertEquals(2, db.size(), "no duplicate task");
        assertEquals("A", service.priorityQueue().get(0).medicineName, "heap was re-ordered by updatePriority");
        assertEquals(2, service.heap().size());
    }

    @Test void expiringStockRaisesPriority() {
        Medicine a = med("m1", "A", 100, 5, Criticality.MEDIUM);
        Medicine b = med("m2", "B", 100, 5, Criticality.MEDIUM);
        service.openOrUpdate(a, pos(a, 80, 200), "low");
        service.openOrUpdate(b, pos(b, 80, 3), "low + expiring in 3 days");
        assertEquals("B", service.priorityQueue().get(0).medicineName);
    }

    @Test void emergencyOverrideJumpsTheQueueAndRecordsReasonAndUser() {
        Medicine a = med("m1", "A", 100, 10, Criticality.CRITICAL);
        Medicine b = med("m2", "B", 100, 1, Criticality.LOW);
        service.openOrUpdate(a, pos(a, 1, 10), "critical");
        when(medicines.findById("m2")).thenReturn(Optional.of(b));
        b.active = true;
        when(inputs.position(b)).thenReturn(pos(b, 90, 200));
        ReorderTask t = service.emergency(new RestockService.EmergencyRequest("m2", "Ward outbreak - need stock today", null), pharmacyMgr);
        assertTrue(t.emergency);
        assertEquals(1000.0, t.priorityScore, "default emergency override comes from configuration");
        assertEquals("manager", t.emergencyBy);
        assertEquals("Ward outbreak - need stock today", t.emergencyReason);
        assertEquals("B", service.priorityQueue().get(0).medicineName);
        assertTrue(service.priorityQueue().get(0).priorityScore > service.priorityQueue().get(0).computedScore);
    }

    @Test void emergencyOnAnOpenTaskKeepsOneTaskAndCustomOverrideIsUsed() {
        Medicine a = med("m1", "A", 100, 10, Criticality.MEDIUM);
        a.active = true;
        service.openOrUpdate(a, pos(a, 50, 200), "low");
        when(medicines.findById("m1")).thenReturn(Optional.of(a));
        when(inputs.position(a)).thenReturn(pos(a, 50, 200));
        ReorderTask t = service.emergency(new RestockService.EmergencyRequest("m1", "Urgent request from ICU", 250.0), pharmacyMgr);
        assertEquals(1, db.size());
        assertEquals(250.0, t.priorityScore);
    }

    @Test void approveAndRejectRemoveTheTaskFromTheHeapAndAreFinal() {
        Medicine a = med("m1", "A", 100, 10, Criticality.MEDIUM);
        Medicine b = med("m2", "B", 100, 10, Criticality.MEDIUM);
        ReorderTask ta = service.openOrUpdate(a, pos(a, 10, 200), "low").orElseThrow();
        ReorderTask tb = service.openOrUpdate(b, pos(b, 20, 200), "low").orElseThrow();
        ReorderTask approved = service.approve(ta.id, "ok", inventory);
        assertEquals(TaskStatus.APPROVED, approved.status);
        assertEquals("inventory", approved.decidedBy);
        assertEquals(1, service.heap().size());
        assertEquals("EXTRACT_MAX", service.heap().operations().get(0).type(), "approving the highest-priority task is an extractMax");
        assertEquals(ApiExceptionStatus.CONFLICT, status(() -> service.approve(ta.id, "again", inventory)));
        assertEquals(ApiExceptionStatus.BAD_REQUEST, status(() -> service.reject(tb.id, " ", inventory)));
        ReorderTask rejected = service.reject(tb.id, "Overstocked in ward stores", inventory);
        assertEquals(TaskStatus.REJECTED, rejected.status);
        assertNull(rejected.activeKey, "a rejected task no longer blocks a new one");
        assertEquals(0, service.heap().size());
        assertEquals("EXTRACT_MAX", service.heap().operations().get(0).type());
        assertTrue(service.heap().validHeap() && service.heap().indexConsistent());
    }

    @Test void decidingANonTopTaskDeletesItById() {
        Medicine a = med("m1", "A", 100, 10, Criticality.MEDIUM);
        Medicine b = med("m2", "B", 100, 10, Criticality.MEDIUM);
        ReorderTask ta = service.openOrUpdate(a, pos(a, 10, 200), "low").orElseThrow();
        service.openOrUpdate(b, pos(b, 90, 200), "low");               // B is less urgent -> not the root
        service.reject(service.priorityQueue().get(1).id, "not needed", inventory);
        assertEquals("DELETE", service.heap().operations().get(0).type());
        assertEquals(ta.id, service.priorityQueue().get(0).id);
    }

    @Test void recentlyRejectedMedicineIsNotReopenedAutomaticallyButEmergencyStillWorks() {
        Medicine a = med("m1", "A", 100, 10, Criticality.MEDIUM);
        a.active = true;
        ReorderTask t = service.openOrUpdate(a, pos(a, 10, 200), "low").orElseThrow();
        service.reject(t.id, "not needed now", inventory);
        t.decidedAt = Instant.now(clock).minusSeconds(3600);              // rejected one hour ago (< 24 h cool-down)
        assertTrue(service.openOrUpdate(a, pos(a, 10, 200), "low again").isEmpty());
        when(medicines.findById("m1")).thenReturn(Optional.of(a));
        when(inputs.position(a)).thenReturn(pos(a, 10, 200));
        assertEquals(TaskStatus.OPEN, service.emergency(new RestockService.EmergencyRequest("m1", "Genuine emergency now", null), pharmacyMgr).status);
        t.decidedAt = Instant.now(clock).minusSeconds(48 * 3600);
    }

    @Test void heapIsRebuiltFromPersistedOpenTasksAfterARestart() {
        Medicine a = med("m1", "A", 100, 10, Criticality.MEDIUM);
        Medicine b = med("m2", "B", 100, 10, Criticality.HIGH);
        service.openOrUpdate(a, pos(a, 10, 200), "low");
        service.openOrUpdate(b, pos(b, 10, 200), "low");
        String topBefore = service.priorityQueue().get(0).medicineName;
        scheduler.rebuild(List.of());                                      // simulate losing the in-memory heap
        assertEquals(0, service.heap().size());
        assertEquals(2, service.rebuildHeap());
        assertEquals(topBefore, service.priorityQueue().get(0).medicineName);
        assertTrue(service.heap().validHeap() && service.heap().indexConsistent());
    }

    @Test void cancelWhenStockRecoveredRemovesOpenNonEmergencyTasksOnly() {
        Medicine a = med("m1", "A", 100, 10, Criticality.MEDIUM);
        ReorderTask t = service.openOrUpdate(a, pos(a, 10, 200), "low").orElseThrow();
        service.cancelIfRecovered("m1", "stock recovered");
        assertEquals(TaskStatus.CANCELLED, db.get(t.id).status);
        assertEquals(0, service.heap().size());
    }

    // ------------------------------------------------------------------ helpers

    private enum ApiExceptionStatus { CONFLICT, BAD_REQUEST, OTHER }

    private static ApiExceptionStatus status(Runnable r) {
        ApiException e = assertThrows(ApiException.class, r::run);
        return e.getStatus() == HttpStatus.CONFLICT ? ApiExceptionStatus.CONFLICT
                : e.getStatus() == HttpStatus.BAD_REQUEST ? ApiExceptionStatus.BAD_REQUEST : ApiExceptionStatus.OTHER;
    }
}
