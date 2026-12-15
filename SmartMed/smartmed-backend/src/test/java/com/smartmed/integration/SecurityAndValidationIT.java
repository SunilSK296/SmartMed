package com.smartmed.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** FR-01, NFR-10, NFR-15, NFR-18: authentication, role-based authorization (server side), validation, error format. */
class SecurityAndValidationIT extends AbstractIntegrationTest {

    @Test void loginReturnsTokenAndProfileAndBadCredentialsAre401() {
        Api ok = post("/api/v1/auth/login", null, Map.of("username", "staff", "password", "Staff@12345"));
        assertEquals(200, ok.status());
        assertEquals("PHARMACY_STAFF", ok.json().get("user").get("role").asText());
        assertEquals("Bearer", ok.json().get("tokenType").asText());
        Api bad = post("/api/v1/auth/login", null, Map.of("username", "staff", "password", "nope"));
        assertEquals(401, bad.status());
        assertEquals("BAD_CREDENTIALS", bad.json().get("code").asText());
        assertEquals(401, get("/api/v1/medicines", null).status(), "no token");
        assertEquals(401, get("/api/v1/medicines", "garbage.token.value").status(), "invalid token");
    }

    @Test void inventoryOperationsAreDeniedToUnauthorisedRoles() {
        String staff = staff();
        String inv = inventory();
        String mgr = manager();
        String med = medicineId("PCM", staff);
        Map<String, Object> newMed = Map.of("code", "IT-1", "name", "IT Medicine", "reorderLevel", 10, "criticalLevel", 5);
        assertEquals(403, post("/api/v1/medicines", staff, newMed).status());
        assertEquals(403, post("/api/v1/medicines", inv, newMed).status(), "only the Pharmacy Manager manages master data");
        assertEquals(201, post("/api/v1/medicines", mgr, newMed).status());
        assertEquals(403, get("/api/v1/restock/tasks", staff).status());
        assertEquals(403, get("/api/v1/audit-logs", staff).status());
        assertEquals(403, get("/api/v1/engines/status", staff).status());
        assertEquals(403, get("/api/v1/suppliers", staff).status());
        assertEquals(403, post("/api/v1/restock/tasks/emergency", inv, Map.of("medicineId", med, "reason", "not allowed for inventory")).status());
        assertEquals(403, post("/api/v1/consumption", inv, Map.of("medicineId", med, "quantity", 1, "department", "ICU")).status(),
                "only Pharmacy Staff record consumption");
        assertEquals(403, post("/api/v1/stock-events", staff, Map.of("type", "RECEIPT", "medicineId", med, "quantity", 5,
                "batchNumber", "X", "expiryDate", "2030-01-01")).status());
        assertEquals(403, get("/api/v1/reports/consumption", inv).status(), "department-wise reports are for the Pharmacy Manager");
        assertEquals(200, get("/api/v1/reports/stock", inv).status());
    }

    @Test void staffSeeOnlyTheirOwnConsumptionAndNoRestockFigures() {
        String staff = staff();
        String mgr = manager();
        Api mine = get("/api/v1/consumption?size=5", staff);
        assertEquals(200, mine.status());
        for (var row : mine.json().get("content")) {
            assertEquals(me(staff), row.get("userId").asText());
        }
        Api staffSummary = get("/api/v1/dashboard/summary", staff);
        assertFalse(staffSummary.json().has("openRestockTasks"), "restock figures are hidden from staff");
        assertTrue(get("/api/v1/dashboard/summary", mgr).json().has("openRestockTasks"));
    }

    @Test void inventoryManagerAuditViewIsRestrictedToOperationalCategories() {
        Api r = get("/api/v1/audit-logs?size=100", inventory());
        assertEquals(200, r.status());
        for (var row : r.json().get("content")) {
            assertTrue(java.util.List.of("STOCK", "RESTOCK", "PROCUREMENT").contains(row.get("category").asText()));
        }
        assertEquals(0, get("/api/v1/audit-logs?category=SECURITY", inventory()).json().get("totalElements").asInt());
        assertTrue(get("/api/v1/audit-logs?category=SECURITY", manager()).json().get("totalElements").asInt() > 0);
    }

    @Test void validationErrorsAre400WithDetailsAndNotFoundIs404Json() {
        String staff = staff();
        String med = medicineId("PCM", staff);
        Api zero = post("/api/v1/consumption", staff, Map.of("medicineId", med, "quantity", 0, "department", "ICU"));
        assertEquals(400, zero.status());
        assertEquals("VALIDATION_FAILED", zero.json().get("code").asText());
        assertTrue(zero.json().get("details").toString().contains("quantity"));
        assertEquals(400, post("/api/v1/consumption", staff, "{not json").status());
        assertEquals(400, post("/api/v1/consumption", staff, Map.of("medicineId", med, "quantity", 1, "department", "Cafeteria")).status());
        Api nf = get("/api/v1/medicines/000000000000000000000000", staff);
        assertEquals(404, nf.status());
        assertEquals("NOT_FOUND", nf.json().get("code").asText());
        assertTrue(nf.contentType().contains("json"));
    }

    @Test void duplicateMedicineCodeIsAConflict() {
        String mgr = manager();
        Map<String, Object> m = Map.of("code", "DUP-1", "name", "Dup", "reorderLevel", 10, "criticalLevel", 5);
        assertEquals(201, post("/api/v1/medicines", mgr, m).status());
        assertEquals(409, post("/api/v1/medicines", mgr, m).status());
    }

    @Test void logoutRevokesTheToken() {
        String t = staff();
        assertEquals(200, get("/api/v1/auth/me", t).status());
        assertEquals(204, post("/api/v1/auth/logout", t, null).status());
        assertEquals(401, get("/api/v1/auth/me", t).status());
    }

    private String me(String token) {
        return get("/api/v1/auth/me", token).json().get("id").asText();
    }
}
