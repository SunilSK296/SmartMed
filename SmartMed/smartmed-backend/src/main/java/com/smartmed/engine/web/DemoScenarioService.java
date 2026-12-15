package com.smartmed.engine.web;

import com.smartmed.common.ApiException;
import com.smartmed.config.AppProperties;
import com.smartmed.consumption.ConsumptionAllocation;
import com.smartmed.batch.StockBatch;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.engine.database.transaction.FailureInjector;
import com.smartmed.engine.os.events.AllocationLine;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.worker.OsMetrics;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.engine.os.worker.SubmitOutcome;
import com.smartmed.engine.web.notification.NotificationDoc;
import com.smartmed.engine.web.notification.NotificationFailureSimulator;
import com.smartmed.engine.web.notification.NotificationService;
import com.smartmed.inventory.StockEventService;
import com.smartmed.medicine.Medicine;
import com.smartmed.security.AuthUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Live demonstrations of the engines on a clearly labelled DEMO medicine ({@code DEMO-PARACETAMOL}). Every scenario
 * resets that medicine, runs real events through the real engine and reports the observed outcome - nothing is faked.
 */
@Service
public class DemoScenarioService {

    public record EventLine(String label, long quantity, String submit, String status, String errorCode, String worker,
                            int attempts, long latencyMs, List<String> allocations) { }

    public record Report(String scenario, String description, Instant ranAt, long initialStock, long finalStock,
                         List<EventLine> events, Map<String, Object> observations, boolean passed) { }

    static final String CODE = "DEMO-PARACETAMOL";

    private final MongoTemplate mongo;
    private final StockEngine engine;
    private final StockEventService events;
    private final FailureInjector injector;
    private final NotificationService notifications;
    private final NotificationFailureSimulator simulator;
    private final AppProperties props;
    private final Clock clock;
    private final ReentrantLock running = new ReentrantLock();

    public DemoScenarioService(MongoTemplate mongo, StockEngine engine, StockEventService events, FailureInjector injector,
                               NotificationService notifications, NotificationFailureSimulator simulator,
                               AppProperties props, Clock clock) {
        this.mongo = mongo;
        this.engine = engine;
        this.events = events;
        this.injector = injector;
        this.notifications = notifications;
        this.simulator = simulator;
        this.props = props;
        this.clock = clock;
    }

    public Report run(String scenario, AuthUser user) {
        if (!props.demo().enabled()) {
            throw ApiException.forbidden("Demo scenarios are disabled (smartmed.demo.enabled=false)");
        }
        if (!running.tryLock()) {
            throw ApiException.conflict("DEMO_BUSY", "Another demo scenario is running - wait a moment");
        }
        try {
            return switch (scenario.toLowerCase()) {
                case "concurrent" -> concurrent(user);
                case "duplicate" -> duplicate(user);
                case "insufficient" -> insufficient(user);
                case "fefo" -> fefo(user);
                case "rollback" -> rollback(user);
                case "notification-retry" -> notificationRetry(user);
                default -> throw ApiException.badRequest("Unknown scenario '" + scenario
                        + "'. Use: concurrent, duplicate, insufficient, fefo, rollback, notification-retry");
            };
        } finally {
            running.unlock();
        }
    }

    // ------------------------------------------------------------------ scenarios

    private Report concurrent(AuthUser u) {
        Medicine m = reset(new long[][]{{100, 200}});
        String run = runId();
        OsMetrics before = engine.metrics();
        long[] qty = {30, 40, 50};
        String[] dept = {"Department A", "Department B", "Department C"};
        List<Callable<EventLine>> jobs = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            final int k = i;
            jobs.add(() -> submit("Dept " + (char) ('A' + k) + " requests " + qty[k],
                    consume("demo-" + run + "-" + k, m.id, qty[k], dept[k], u)));
        }
        List<EventLine> lines = parallel(jobs);
        long finalStock = current(m.id);
        long deducted = lines.stream().filter(l -> "COMPLETED".equals(l.status())).mapToLong(EventLine::quantity).sum();
        OsMetrics after = engine.metrics();
        Map<String, Object> obs = new LinkedHashMap<>();
        obs.put("totalRequested", 120);
        obs.put("totalDeducted", deducted);
        obs.put("neverExceeds100", deducted <= 100);
        obs.put("stockNeverNegative", finalStock >= 0);
        obs.put("queueLengthNow", after.queueLength());
        obs.put("workersUsed", lines.stream().map(EventLine::worker).distinct().toList());
        obs.put("completedDelta", after.completed() - before.completed());
        obs.put("failedDelta", after.failed() - before.failed());
        obs.put("avgLatencyMs", after.avgLatencyMs());
        return new Report("concurrent", "Paracetamol stock 100; Departments A/B/C request 30, 40 and 50 at the same instant.",
                Instant.now(clock), 100, finalStock, lines, obs, deducted <= 100 && finalStock == 100 - deducted && finalStock >= 0);
    }

    private Report duplicate(AuthUser u) {
        Medicine m = reset(new long[][]{{100, 200}});
        String eventId = "demo-dup-" + runId();
        OsMetrics before = engine.metrics();
        List<Callable<EventLine>> jobs = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            final int k = i;
            jobs.add(() -> submit("Client " + (k + 1) + " (same event id)", consume(eventId, m.id, 10, "ICU", u)));
        }
        List<EventLine> lines = parallel(jobs);
        long finalStock = current(m.id);
        long accepted = lines.stream().filter(l -> "ACCEPTED".equals(l.submit())).count();
        long dups = lines.stream().filter(l -> "DUPLICATE".equals(l.submit())).count();
        Map<String, Object> obs = new LinkedHashMap<>();
        obs.put("accepted", accepted);
        obs.put("duplicatesRejected", dups);
        obs.put("duplicatesRejectedDelta", engine.metrics().duplicatesRejected() - before.duplicatesRejected());
        obs.put("appliedExactlyOnce", finalStock == 90);
        return new Report("duplicate", "The same event id (10 units) is submitted by 10 clients simultaneously.",
                Instant.now(clock), 100, finalStock, lines, obs, accepted == 1 && dups == 9 && finalStock == 90);
    }

    private Report insufficient(AuthUser u) {
        Medicine m = reset(new long[][]{{100, 200}});
        EventLine l = submit("Request 150 of 100", consume("demo-ins-" + runId(), m.id, 150, "Surgery", u));
        long finalStock = current(m.id);
        Map<String, Object> obs = Map.of("rejectedWithoutChange", finalStock == 100, "errorCode", String.valueOf(l.errorCode()));
        return new Report("insufficient", "A request larger than the available stock must fail and change nothing.",
                Instant.now(clock), 100, finalStock, List.of(l), obs, "INSUFFICIENT_STOCK".equals(l.errorCode()) && finalStock == 100);
    }

    private Report fefo(AuthUser u) {
        Medicine m = reset(new long[][]{{30, 20}, {40, 60}, {50, 200}, {25, -5}});
        EventLine l = submit("Consume 80", consume("demo-fefo-" + runId(), m.id, 80, "Pediatrics", u));
        List<StockBatch> bs = mongo.find(Query.query(Criteria.where("medicineId").is(m.id)), StockBatch.class);
        Map<String, Object> obs = new LinkedHashMap<>();
        obs.put("expectedOrder", "30 from earliest-expiry batch, 40 from next, 10 from latest; expired batch untouched");
        bs.stream().sorted((a, b) -> a.expiryDate.compareTo(b.expiryDate))
                .forEach(b -> obs.put("batch " + b.batchNumber + " (exp " + b.expiryDate + ")", b.quantity));
        boolean ok = "COMPLETED".equals(l.status()) && l.allocations().size() == 3;
        return new Report("fefo", "Four batches (one already expired). 80 units are allocated First-Expiry-First-Out.",
                Instant.now(clock), 120, current(m.id), List.of(l), obs, ok);
    }

    private Report rollback(AuthUser u) {
        Medicine m = reset(new long[][]{{60, 30}, {40, 90}});
        String eventId = "demo-rb-" + runId();
        injector.arm(eventId, 10);
        EventLine l;
        try {
            l = submit("Consume 80 with a failure injected after the first batch is decremented",
                    consume(eventId, m.id, 80, "Oncology", u));
        } finally {
            injector.disarm(eventId);
        }
        List<StockBatch> bs = mongo.find(Query.query(Criteria.where("medicineId").is(m.id)), StockBatch.class);
        long journal = mongo.count(Query.query(Criteria.where("eventId").is(eventId)), ConsumptionAllocation.class);
        long logs = mongo.count(Query.query(Criteria.where("eventId").is(eventId)),
                com.smartmed.consumption.ConsumptionLog.class);
        boolean unchanged = bs.stream().mapToLong(b -> b.quantity).sum() == 100 && current(m.id) == 100;
        Map<String, Object> obs = new LinkedHashMap<>();
        obs.put("transactionsEnabled", props.database().transactions());
        obs.put("eventStatus", l.status());
        obs.put("batchQuantities", bs.stream().map(b -> b.batchNumber + "=" + b.quantity).toList());
        obs.put("leftoverAllocationRecords", journal);
        obs.put("consumptionLogRows", logs);
        obs.put("noPartialTransaction", unchanged && journal == 0 && logs == 0);
        return new Report("rollback", "A failure is forced after the first of two batches was decremented; all changes must be undone.",
                Instant.now(clock), 100, current(m.id), List.of(l), obs, "FAILED".equals(l.status()) && unchanged && journal == 0 && logs == 0);
    }

    private Report notificationRetry(AuthUser u) {
        simulator.failNext(1);
        NotificationDoc n = notifications.publish("SYSTEM", "INFO", "Demo notification (retry test)",
                "The first delivery attempt is forced to fail; the dispatcher must retry.", List.of(u.role()), Map.of("demo", true));
        NotificationDoc cur = n;
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            cur = notifications.get(n.id);
            if (cur != null && "DELIVERED".equals(cur.status)) {
                break;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        simulator.failNext(0);
        Map<String, Object> obs = new LinkedHashMap<>();
        obs.put("status", cur == null ? "?" : cur.status);
        obs.put("attempts", cur == null ? 0 : cur.attempts);
        obs.put("lastError", cur == null ? null : cur.lastError);
        boolean ok = cur != null && "DELIVERED".equals(cur.status) && cur.attempts >= 2;
        return new Report("notification-retry", "The notification channel fails once; the outbox retries and delivers.",
                Instant.now(clock), 0, 0, List.of(), obs, ok);
    }

    // ------------------------------------------------------------------ helpers

    private StockEvent consume(String eventId, String medicineId, long qty, String dept, AuthUser u) {
        return StockEvent.builder(eventId, StockEventType.CONSUMPTION, medicineId, qty).department(dept)
                .user(u.id(), u.username()).reason("DEMO").build();
    }

    private EventLine submit(String label, StockEvent ev) {
        StockEventService.Outcome o = events.submit(ev, true);
        EventResult r = o.result();
        List<String> allocs = r == null || r.allocations() == null ? List.of()
                : r.allocations().stream().map((AllocationLine a) -> a.batchNumber() + " x" + a.quantity()).toList();
        return new EventLine(label, ev.quantity(), o.submit() == SubmitOutcome.DUPLICATE ? "DUPLICATE" : "ACCEPTED",
                r == null ? String.valueOf(o.status()) : r.status().name(), r == null ? null : r.errorCode(),
                r == null ? null : r.workerName(), r == null ? 0 : r.attempts(), r == null ? 0 : r.latencyMs(), allocs);
    }

    private List<EventLine> parallel(List<Callable<EventLine>> jobs) {
        ExecutorService pool = Executors.newFixedThreadPool(jobs.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<EventLine>> fs = new ArrayList<>();
        for (Callable<EventLine> j : jobs) {
            fs.add(pool.submit(() -> {
                go.await();
                return j.call();
            }));
        }
        go.countDown();
        List<EventLine> out = new ArrayList<>();
        try {
            for (Future<EventLine> f : fs) {
                out.add(f.get());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(e.getCause());
        } finally {
            pool.shutdown();
        }
        return out;
    }

    private long current(String medicineId) {
        Medicine m = mongo.findById(medicineId, Medicine.class);
        return m == null ? 0 : m.totalQuantity;
    }

    private static String runId() {
        return Long.toString(System.currentTimeMillis(), 36);
    }

    /** Recreates the DEMO medicine with batches {quantity, daysToExpiry}. */
    private Medicine reset(long[][] batches) {
        Medicine m = mongo.findOne(Query.query(Criteria.where("code").is(CODE)), Medicine.class);
        if (m == null) {
            m = new Medicine();
            m.code = CODE;
            m.name = "Paracetamol 500mg (DEMO)";
            m.genericName = "Paracetamol";
            m.form = "Tablet";
            m.strength = "500mg";
            m.unit = "tablets";
            m.reorderLevel = 20;
            m.criticalLevel = 10;
            m.criticality = Criticality.HIGH;
            m.demo = true;
            m.createdAt = Instant.now(clock);
            m.createdBy = "demo";
            m = mongo.insert(m);
        }
        String id = m.id;
        Query byMed = Query.query(Criteria.where("medicineId").is(id));
        mongo.remove(byMed, StockBatch.class);
        mongo.remove(byMed, ConsumptionAllocation.class);
        mongo.remove(byMed, com.smartmed.consumption.ConsumptionLog.class);
        mongo.remove(byMed, com.smartmed.engine.database.StockEventRecord.class);
        long total = 0;
        int n = 1;
        for (long[] b : batches) {
            StockBatch sb = new StockBatch();
            sb.medicineId = id;
            sb.batchNumber = "DEMO-B" + n++;
            sb.quantity = b[0];
            sb.initialQuantity = b[0];
            sb.expiryDate = LocalDate.now(clock).plusDays(b[1]);
            sb.receivedDate = LocalDate.now(clock).minusDays(1);
            sb.demo = true;
            sb.createdAt = Instant.now(clock);
            sb.updatedAt = sb.createdAt;
            mongo.insert(sb);
            total += b[0];
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), new org.springframework.data.mongodb.core.query.Update()
                .set("totalQuantity", total).set("appliedEventIds", new ArrayList<String>()).set("active", true), Medicine.class);
        return mongo.findById(id, Medicine.class);
    }
}
