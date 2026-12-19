package com.smartmed.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Complete workflow (FR-04..FR-20): consumption -> low/critical stock -> alert -> restock task in the heap ->
 * approval -> purchase order -> stock receipt -> stock restored, order received, task fulfilled -> reports.
 */
class EndToEndWorkflowIT extends AbstractIntegrationTest {

    @Test void consumptionToRestockReceipt() {
        String staff = staff();
        String inv = inventory();
        String mgr = manager();
        String med = medicineId("AZI", staff);                           // seeded well stocked (400 tablets, reorder 150)

        // 1. staff consume enough to fall below the reorder level
        for (int i = 0; i < 4; i++) {
            Api c = post("/api/v1/consumption", staff, Map.of("medicineId", med, "quantity", 80, "department", "ICU"));
            assertEquals(201, c.status(), c.body());
            assertTrue(c.json().get("latencyMs").asLong() < 1000);
        }
        // idempotent replay returns 200 and does not deduct again
        Api first = post("/api/v1/consumption", staff, Map.of("medicineId", med, "quantity", 5, "department", "ICU", "eventId", "e2e-replay"));
        Api replay = post("/api/v1/consumption", staff, Map.of("medicineId", med, "quantity", 5, "department", "ICU", "eventId", "e2e-replay"));
        assertEquals(201, first.status());
        assertEquals(200, replay.status());
        assertTrue(replay.json().get("duplicate").asBoolean());
        // insufficient stock
        assertEquals(422, post("/api/v1/consumption", staff, Map.of("medicineId", med, "quantity", 100000, "department", "ICU")).status());

        // 2. low/critical alert + restock task appear (asynchronous monitor)
        assertTrue(eventually(10_000, () -> alertExists(staff, med)), "alert not raised");
        assertTrue(eventually(10_000, () -> taskFor(inv, med) != null), "restock task not created");
        JsonNode task = taskFor(inv, med);
        assertEquals("OPEN", task.get("status").asText());
        assertTrue(task.get("priorityScore").asDouble() > 0);

        // 3. the heap reflects exactly the persisted OPEN tasks
        JsonNode heap = get("/api/v1/engines/daa/heap", inv).json();
        assertTrue(heap.get("validHeap").asBoolean());
        assertTrue(heap.get("indexConsistent").asBoolean());
        assertEquals(get("/api/v1/restock/tasks/priority", inv).json().size(), heap.get("size").asInt());

        // 4. approve -> order -> send -> receive
        String taskId = task.get("id").asText();
        assertEquals(200, post("/api/v1/restock/tasks/" + taskId + "/approve", inv, Map.of("note", "approved in IT")).status());
        assertEquals(409, post("/api/v1/restock/tasks/" + taskId + "/approve", inv, Map.of("note", "again")).status());
        JsonNode suppliers = get("/api/v1/suppliers", inv).json().get("content");
        Api po = post("/api/v1/purchase-orders", inv, Map.of("supplierId", suppliers.get(0).get("id").asText(), "taskId", taskId,
                "items", List.of(Map.of("medicineId", med, "quantity", 500, "unitCost", 12.5))));
        assertEquals(201, po.status(), po.body());
        String poId = po.json().get("order").get("id").asText();
        assertEquals("SENT", post("/api/v1/purchase-orders/" + poId + "/send", inv, null).json().get("order").get("status").asText());
        long before = get("/api/v1/medicines/" + med, staff).json().get("totalQuantity").asLong();
        Api rcpt = post("/api/v1/stock-receipts", inv, Map.of("purchaseOrderId", poId, "idempotencyKey", "e2e-rcpt-1", "lines",
                List.of(Map.of("medicineId", med, "batchNumber", "IT-NEW-1", "quantity", 500, "expiryDate", LocalDate.now().plusYears(2).toString()))));
        assertEquals(201, rcpt.status(), rcpt.body());
        assertEquals(before + 500, get("/api/v1/medicines/" + med, staff).json().get("totalQuantity").asLong());
        // retrying the same receipt does not add stock twice
        assertEquals(201, post("/api/v1/stock-receipts", inv, Map.of("purchaseOrderId", poId, "idempotencyKey", "e2e-rcpt-1", "lines",
                List.of(Map.of("medicineId", med, "batchNumber", "IT-NEW-1", "quantity", 500, "expiryDate", LocalDate.now().plusYears(2).toString())))).status());
        assertEquals(before + 500, get("/api/v1/medicines/" + med, staff).json().get("totalQuantity").asLong());
        assertEquals("RECEIVED", get("/api/v1/purchase-orders/" + poId, inv).json().get("order").get("status").asText());
        assertEquals("FULFILLED", get("/api/v1/restock/tasks/" + taskId, inv).json().get("status").asText());
        // over-receipt is refused
        assertEquals(409, post("/api/v1/stock-receipts", inv, Map.of("purchaseOrderId", poId, "lines",
                List.of(Map.of("medicineId", med, "batchNumber", "IT-NEW-2", "quantity", 1, "expiryDate", LocalDate.now().plusYears(2).toString())))).status());

        // 5. notifications were created for the managers
        assertTrue(get("/api/v1/notifications", mgr).json().size() > 0);
    }

    @Test void emergencyRestockAndRejectionFlow() {
        String mgr = manager();
        String inv = inventory();
        String med = medicineId("ASP", mgr);
        Api e = post("/api/v1/restock/tasks/emergency", mgr, Map.of("medicineId", med, "reason", "ICU outbreak - urgent supply", "overrideScore", 900));
        assertEquals(201, e.status(), e.body());
        assertTrue(e.json().get("emergency").asBoolean());
        JsonNode queue = get("/api/v1/restock/tasks/priority", inv).json();
        assertEquals(med, queue.get(0).get("task").get("medicineId").asText(), "emergency override is served first");
        assertEquals(1, queue.get(0).get("rank").asInt());
        String id = e.json().get("id").asText();
        assertEquals(400, post("/api/v1/restock/tasks/" + id + "/reject", inv, Map.of("note", "")).status(), "reason required");
        assertEquals(200, post("/api/v1/restock/tasks/" + id + "/reject", inv, Map.of("note", "duplicate request")).status());
    }

    @Test void reportsAndExports() {
        String mgr = manager();
        Api csv = get("/api/v1/reports/consumption?format=csv", mgr);
        assertEquals(200, csv.status());
        assertTrue(csv.contentType().contains("csv"));
        assertTrue(csv.body().contains("MEDICINE-WISE") && csv.body().contains("DEPARTMENT-WISE"));
        Api pdf = get("/api/v1/reports/stock?format=pdf", mgr);
        assertEquals(200, pdf.status());
        assertTrue(pdf.contentType().contains("pdf"));
        assertTrue(pdf.body().startsWith("%PDF"));
        JsonNode analytics = get("/api/v1/dashboard/analytics?days=30", mgr).json();
        assertTrue(analytics.get("consumptionByDay").size() > 0);
        assertTrue(analytics.get("byDepartment").size() >= 5, "at least 5 departments in the demo data");
    }

    @Test void seededDemoDataMeetsTheSpecification() {
        String mgr = manager();
        assertTrue(get("/api/v1/medicines?size=100", mgr).json().get("totalElements").asInt() >= 20);
        assertTrue(get("/api/v1/restock/tasks?status=OPEN&size=100", mgr).json().get("totalElements").asInt() >= 9,
                "seed creates >= 10 tasks, one of which is approved and ordered");
        assertTrue(get("/api/v1/suppliers", mgr).json().get("totalElements").asInt() >= 3);
        JsonNode counts = get("/api/v1/engines/status", mgr).json().get("engines").get(2).get("details").get("collections");
        for (String c : List.of("medicine_types", "medicines", "users", "stock_batches", "consumption_log", "consumption_allocations",
                "low_stock_alerts", "reorder_tasks", "suppliers", "purchase_orders", "purchase_order_items", "audit_log")) {
            assertTrue(counts.has(c), c);
        }
    }

    private boolean alertExists(String token, String medicineId) {
        for (JsonNode a : get("/api/v1/dashboard/stock-alerts?size=100", token).json().get("content")) {
            if (medicineId.equals(a.get("medicineId").asText())) return true;
        }
        return false;
    }

    private JsonNode taskFor(String token, String medicineId) {
        for (JsonNode t : get("/api/v1/restock/tasks?status=OPEN&size=100", token).json().get("content")) {
            if (medicineId.equals(t.get("medicineId").asText())) return t;
        }
        return null;
    }
}
