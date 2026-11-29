package com.smartmed.inventory;

import com.smartmed.config.AppProperties;
import com.smartmed.engine.database.repository.LowStockAlertRepository;
import com.smartmed.engine.database.service.Aggs;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.medicine.Medicine;
import com.smartmed.purchaseorder.PoStatus;
import com.smartmed.purchaseorder.PurchaseOrder;
import com.smartmed.restock.ReorderTask;
import com.smartmed.restock.TaskStatus;
import com.smartmed.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.BasicQuery;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/** Dashboard summary, alert listing and analytics (FR-18). Restock/procurement figures are hidden from Pharmacy Staff. */
@Service
public class DashboardService {

    /** Null fields are omitted from the JSON (role-based data access). */
    public record Summary(Instant generatedAt, long activeMedicines, long totalUnits, long outOfStock, long criticalStock,
                          long lowStock, long expiringSoon, long expired, long consumptionToday, long consumptionEventsToday,
                          Long openRestockTasks, Long emergencyTasks, Long openPurchaseOrders, Integer queueLength,
                          Long failedEvents) { }

    public record DayPoint(String date, long quantity, long events) { }

    public record NamedValue(String name, long quantity, long events) { }

    public record Analytics(int days, List<DayPoint> consumptionByDay, List<NamedValue> byDepartment,
                            List<NamedValue> topMedicines, Map<String, Long> stockStatus, Map<String, Long> priorityBuckets) { }

    private final MongoTemplate mongo;
    private final LowStockAlertRepository alerts;
    private final StockEngine engine;
    private final AppProperties props;
    private final Clock clock;

    public DashboardService(MongoTemplate mongo, LowStockAlertRepository alerts, StockEngine engine, AppProperties props,
                            Clock clock) {
        this.mongo = mongo;
        this.alerts = alerts;
        this.engine = engine;
        this.props = props;
        this.clock = clock;
    }

    private long countMedicines(Document extra) {
        Document f = new Document("active", true);
        extra.forEach(f::append);
        return mongo.count(new BasicQuery(f), Medicine.class);
    }

    public Map<String, Long> stockStatusCounts() {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("OUT", countMedicines(new Document("totalQuantity", new Document("$lte", 0L))));
        m.put("CRITICAL", countMedicines(new Document("$expr", new Document("$and", List.of(
                new Document("$gt", List.of("$totalQuantity", 0)),
                new Document("$lte", List.of("$totalQuantity", "$criticalLevel")))))));
        m.put("LOW", countMedicines(new Document("$expr", new Document("$and", List.of(
                new Document("$gt", List.of("$totalQuantity", "$criticalLevel")),
                new Document("$lte", List.of("$totalQuantity", "$reorderLevel")))))));
        m.put("OK", countMedicines(new Document("$expr", new Document("$gt", List.of("$totalQuantity", "$reorderLevel")))));
        return m;
    }

    public Summary summary(Role role) {
        Map<String, Long> st = stockStatusCounts();
        long units = 0;
        List<Document> sum = Aggs.run(mongo, "medicines", List.of(
                new Document("$match", new Document("active", true)),
                new Document("$group", new Document("_id", null).append("t", new Document("$sum", "$totalQuantity")))));
        if (!sum.isEmpty()) {
            units = Aggs.asLong(sum.get(0).get("t"));
        }
        Date startOfDay = Date.from(LocalDate.now(clock).atStartOfDay().toInstant(ZoneOffset.UTC));
        List<Document> today = Aggs.run(mongo, "consumption_log", List.of(
                new Document("$match", new Document("consumedAt", new Document("$gte", startOfDay))),
                new Document("$group", new Document("_id", null).append("q", new Document("$sum", "$quantity"))
                        .append("n", new Document("$sum", 1)))));
        long qToday = today.isEmpty() ? 0 : Aggs.asLong(today.get(0).get("q"));
        long nToday = today.isEmpty() ? 0 : Aggs.asLong(today.get(0).get("n"));
        long soon = alerts.countByStatus("OPEN") == 0 ? 0 : mongo.count(
                Query.query(Criteria.where("status").is("OPEN").and("type").is(AlertType.EXPIRY_SOON)), LowStockAlert.class);
        long expired = mongo.count(Query.query(Criteria.where("status").is("OPEN").and("type").is(AlertType.EXPIRED)),
                LowStockAlert.class);
        boolean managers = role != Role.PHARMACY_STAFF;
        Long openTasks = null;
        Long emergencies = null;
        Long openPos = null;
        Integer queue = null;
        Long failed = null;
        if (managers) {
            openTasks = mongo.count(Query.query(Criteria.where("status").is(TaskStatus.OPEN)), ReorderTask.class);
            emergencies = mongo.count(Query.query(Criteria.where("status").is(TaskStatus.OPEN).and("emergency").is(true)),
                    ReorderTask.class);
            openPos = mongo.count(Query.query(Criteria.where("status").in(PoStatus.CREATED, PoStatus.SENT,
                    PoStatus.PARTIALLY_RECEIVED)), PurchaseOrder.class);
            queue = engine.metrics().queueLength();
            failed = engine.metrics().failed();
        }
        return new Summary(Instant.now(clock), countMedicines(new Document()), units, st.get("OUT"), st.get("CRITICAL"),
                st.get("LOW"), soon, expired, qToday, nToday, openTasks, emergencies, openPos, queue, failed);
    }

    public Page<LowStockAlert> alertPage(String type, String status, Pageable pageable) {
        Document f = new Document("status", status == null || status.isBlank() ? "OPEN" : status.toUpperCase());
        if (type != null && !type.isBlank()) {
            f.append("type", type.toUpperCase());
        }
        return Pages.find(mongo, f, pageable, LowStockAlert.class);
    }

    public Analytics analytics(int days) {
        int d = Math.max(1, Math.min(days, 365));
        Date from = Date.from(Instant.now(clock).minus(d, ChronoUnit.DAYS));
        Document match = new Document("$match", new Document("consumedAt", new Document("$gte", from)));
        List<DayPoint> byDay = new ArrayList<>();
        for (Document r : Aggs.run(mongo, "consumption_log", List.of(match,
                new Document("$group", new Document("_id", new Document("$dateToString",
                        new Document("format", "%Y-%m-%d").append("date", "$consumedAt")))
                        .append("q", new Document("$sum", "$quantity")).append("n", new Document("$sum", 1))),
                new Document("$sort", new Document("_id", 1))))) {
            byDay.add(new DayPoint(r.getString("_id"), Aggs.asLong(r.get("q")), Aggs.asLong(r.get("n"))));
        }
        List<NamedValue> dept = named(Aggs.run(mongo, "consumption_log", List.of(match,
                new Document("$group", new Document("_id", "$department").append("q", new Document("$sum", "$quantity"))
                        .append("n", new Document("$sum", 1))),
                new Document("$sort", new Document("q", -1)))));
        List<NamedValue> top = named(Aggs.run(mongo, "consumption_log", List.of(match,
                new Document("$group", new Document("_id", "$medicineName").append("q", new Document("$sum", "$quantity"))
                        .append("n", new Document("$sum", 1))),
                new Document("$sort", new Document("q", -1)), new Document("$limit", 10))));
        Map<String, Long> buckets = new LinkedHashMap<>();
        double[][] ranges = {{0, 25}, {25, 50}, {50, 75}, {75, 100}, {100, Double.MAX_VALUE}};
        String[] names = {"0-25", "25-50", "50-75", "75-100", "100+ (emergency)"};
        for (int i = 0; i < ranges.length; i++) {
            Criteria c = Criteria.where("status").is(TaskStatus.OPEN).and("priorityScore").gte(ranges[i][0]).lt(ranges[i][1]);
            buckets.put(names[i], mongo.count(Query.query(c), ReorderTask.class));
        }
        return new Analytics(d, byDay, dept, top, stockStatusCounts(), buckets);
    }

    private static List<NamedValue> named(List<Document> rows) {
        List<NamedValue> out = new ArrayList<>();
        for (Document r : rows) {
            out.add(new NamedValue(String.valueOf(r.get("_id")), Aggs.asLong(r.get("q")), Aggs.asLong(r.get("n"))));
        }
        return out;
    }
}
