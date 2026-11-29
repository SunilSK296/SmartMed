package com.smartmed.engine.web;

import com.smartmed.config.AppProperties;
import com.smartmed.engine.daa.scheduler.HeapSnapshot;
import com.smartmed.engine.daa.scheduler.RestockPriorityScheduler;
import com.smartmed.engine.database.transaction.TransactionalExecutor;
import com.smartmed.engine.os.worker.OsMetrics;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.engine.web.notification.NotificationFailureSimulator;
import com.smartmed.engine.web.websocket.WebSocketHub;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Health/metrics of the four engines (NFR-20) and the periodic real-time metrics push. */
@Service
public class EngineStatusService {

    private static final List<String> COLLECTIONS = List.of("medicine_types", "medicines", "users", "stock_batches",
            "consumption_log", "consumption_allocations", "low_stock_alerts", "reorder_tasks", "suppliers",
            "purchase_orders", "purchase_order_items", "stock_receipts", "audit_log", "stock_events", "notifications");

    private final StockEngine engine;
    private final RestockPriorityScheduler scheduler;
    private final MongoTemplate mongo;
    private final TransactionalExecutor tx;
    private final WebSocketHub hub;
    private final AppProperties props;

    public EngineStatusService(StockEngine engine, RestockPriorityScheduler scheduler, MongoTemplate mongo,
                               TransactionalExecutor tx, WebSocketHub hub, AppProperties props,
                               NotificationFailureSimulator simulator) {
        this.engine = engine;
        this.scheduler = scheduler;
        this.mongo = mongo;
        this.tx = tx;
        this.hub = hub;
        this.props = props;
    }

    public Map<String, Object> status() {
        OsMetrics os = engine.metrics();
        HeapSnapshot heap = scheduler.snapshot();
        List<Map<String, Object>> engines = new ArrayList<>();
        engines.add(engineMap("E1", "Concurrency & Stock Engine", "Operating Systems", os.running(),
                Map.of("workers", os.workerCount(), "activeWorkers", os.activeWorkers(), "queueLength", os.queueLength(),
                        "queueCapacity", os.queueCapacity(), "completed", os.completed(), "failed", os.failed(),
                        "duplicatesRejected", os.duplicatesRejected(), "avgLatencyMs", os.avgLatencyMs())));
        engines.add(engineMap("E2", "Priority Scheduling Engine", "Design & Analysis of Algorithms",
                heap.validHeap() && heap.indexConsistent(),
                Map.of("heapSize", heap.size(), "validHeap", heap.validHeap(), "indexConsistent", heap.indexConsistent(),
                        "highest", heap.highest() == null ? "-" : heap.highest().medicineName(),
                        "comparisons", heap.stats().comparisons(), "swaps", heap.stats().swaps())));
        boolean dbUp;
        Map<String, Object> db = new LinkedHashMap<>();
        try {
            mongo.getDb().runCommand(new Document("ping", 1));
            dbUp = true;
            Map<String, Long> counts = new LinkedHashMap<>();
            COLLECTIONS.forEach(c -> counts.put(c, mongo.getCollection(c).estimatedDocumentCount()));
            db.put("collections", counts);
        } catch (RuntimeException e) {
            dbUp = false;
            db.put("error", String.valueOf(e.getMessage()));
        }
        db.put("transactions", tx.enabled());
        db.put("database", mongo.getDb().getName());
        engines.add(engineMap("E3", "Database Engine", "Database Management Systems", dbUp, db));
        engines.add(engineMap("E4", "Web Technologies Engine", "Web Technologies", true,
                Map.of("websocketSessions", hub.connectedCount(), "apiVersion", "v1")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", Instant.now());
        out.put("engines", engines);
        return out;
    }

    private static Map<String, Object> engineMap(String id, String name, String subject, boolean up, Map<String, ?> details) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("subject", subject);
        m.put("status", up ? "UP" : "DEGRADED");
        m.put("details", details);
        return m;
    }

    @Scheduled(fixedDelayString = "${smartmed.metrics.broadcast-interval-ms:3000}")
    public void pushMetrics() {
        if (hub.connectedCount() == 0) {
            return;
        }
        HeapSnapshot h = scheduler.snapshot();
        hub.broadcast("engine-metrics", Map.of("os", engine.metrics(),
                "heap", Map.of("size", h.size(), "valid", h.validHeap(),
                        "highest", h.highest() == null ? "" : h.highest().medicineName())),
                List.of("INVENTORY_MANAGER", "PHARMACY_MANAGER"));
    }

    public int metricsIntervalMs() {
        return (int) props.metrics().broadcastIntervalMs();
    }
}
