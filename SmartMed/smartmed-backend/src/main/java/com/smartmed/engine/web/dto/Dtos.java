package com.smartmed.engine.web.dto;

import com.smartmed.batch.StockBatch;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.medicine.Medicine;
import com.smartmed.purchaseorder.PurchaseOrder;
import com.smartmed.purchaseorder.PurchaseOrderItem;
import com.smartmed.restock.ReorderTask;
import com.smartmed.security.Role;
import com.smartmed.users.User;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Response DTOs of the REST API (documents with sensitive or derived fields are never exposed directly). */
public final class Dtos {

    private Dtos() {
    }

    public record UserDto(String id, String username, String fullName, String email, Role role, String department,
                          Instant lastLoginAt) {
        public static UserDto from(User u) {
            return new UserDto(u.id, u.username, u.fullName, u.email, u.role, u.department, u.lastLoginAt);
        }
    }

    public record LoginResponse(String token, String tokenType, Instant expiresAt, UserDto user) { }

    public record MedicineDto(String id, String code, String name, String genericName, String typeId, String typeName,
                              String form, String strength, String unit, long reorderLevel, long criticalLevel,
                              Criticality criticality, double unitCost, long totalQuantity, double avgDailyConsumption,
                              String stockStatus, String preferredSupplierId, boolean active, boolean demo, Long version,
                              Instant createdAt, Instant updatedAt) {
        public static MedicineDto from(Medicine m, String typeName) {
            return new MedicineDto(m.id, m.code, m.name, m.genericName, m.typeId, typeName, m.form, m.strength, m.unit,
                    m.reorderLevel, m.criticalLevel, m.criticality, m.unitCost, m.totalQuantity, m.avgDailyConsumption,
                    status(m), m.preferredSupplierId, m.active, m.demo, m.version, m.createdAt, m.updatedAt);
        }

        public static String status(Medicine m) {
            return m.totalQuantity <= 0 ? "OUT" : m.totalQuantity <= m.criticalLevel ? "CRITICAL"
                    : m.totalQuantity <= m.reorderLevel ? "LOW" : "OK";
        }
    }

    public record BatchDto(String id, String medicineId, String medicineName, String batchNumber, String supplierId,
                           String supplierName, long quantity, long initialQuantity, LocalDate expiryDate,
                           LocalDate receivedDate, String status, long daysToExpiry, Long version) {
        public static BatchDto from(StockBatch b, String medicineName, String supplierName, LocalDate today) {
            return new BatchDto(b.id, b.medicineId, medicineName, b.batchNumber, b.supplierId, supplierName, b.quantity,
                    b.initialQuantity, b.expiryDate, b.receivedDate, b.statusOn(today),
                    ChronoUnit.DAYS.between(today, b.expiryDate), b.version);
        }
    }

    public record PurchaseOrderDto(PurchaseOrder order, List<PurchaseOrderItem> items) { }

    /** A restock task and its position in the priority queue (1 = served first). */
    public record TaskView(Integer rank, ReorderTask task) { }

    public record ConsumptionResponse(String eventId, String status, boolean duplicate, Long resultingTotal, long quantity,
                                      long latencyMs, String worker, List<String> allocations) { }

    public record EventAccepted(String eventId, String status, String message) { }

    public record Meta(List<String> departments, List<String> criticalities, List<String> roles, List<String> eventTypes) { }
}
