package com.smartmed.inventory;

import com.smartmed.audit.AuditService;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventListener;
import com.smartmed.engine.web.websocket.WebSocketHub;
import com.smartmed.medicine.Medicine;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Runs after every terminal engine event: writes the audit record (user, timestamp, action, medicine - NFR-17),
 * triggers the inventory evaluation and pushes a real-time update to browsers.
 */
@Component
public class StockPostProcessor implements StockEventListener {

    private final AuditService audit;
    private final InventoryMonitorService monitor;
    private final WebSocketHub hub;
    private final MongoTemplate mongo;

    public StockPostProcessor(AuditService audit, InventoryMonitorService monitor, WebSocketHub hub, MongoTemplate mongo) {
        this.audit = audit;
        this.monitor = monitor;
        this.hub = hub;
        this.mongo = mongo;
    }

    @Override
    public void onCompleted(StockEvent e, EventResult r) {
        String name = nameOf(e.medicineId());
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("quantity", e.quantity());
        d.put("applied", r.quantityApplied());
        d.put("resultingTotal", r.resultingTotal());
        if (e.department() != null) {
            d.put("department", e.department());
        }
        if (e.reason() != null) {
            d.put("reason", e.reason());
        }
        d.put("batches", r.allocations().stream().map(a -> a.batchNumber() + ":" + a.quantity()).toList());
        audit.logAs(e.userId(), e.username(), "STOCK", "STOCK_" + e.type().name(), "StockEvent", e.eventId(),
                e.medicineId(), name, d);
        monitor.scheduleEvaluate(e.medicineId());
        hub.broadcast("stock-update", Map.of("medicineId", e.medicineId(), "medicineName", name == null ? "" : name,
                "type", e.type().name(), "resultingTotal", r.resultingTotal()), null);
    }

    @Override
    public void onFailed(StockEvent e, EventResult r) {
        audit.logAs(e.userId(), e.username(), "STOCK", "STOCK_" + e.type().name() + "_FAILED", "StockEvent", e.eventId(),
                e.medicineId(), nameOf(e.medicineId()),
                Map.of("quantity", e.quantity(), "error", String.valueOf(r.errorCode()),
                        "message", String.valueOf(r.errorMessage())));
    }

    private String nameOf(String medicineId) {
        Medicine m = mongo.findById(medicineId, Medicine.class);
        return m == null ? null : m.name;
    }
}
