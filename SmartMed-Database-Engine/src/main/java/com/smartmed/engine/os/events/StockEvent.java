package com.smartmed.engine.os.events;

import java.time.Instant;
import java.time.LocalDate;

/**
 * An immutable stock event. {@code eventId} is the durable idempotency key: the same id is never
 * applied twice, even across restarts (enforced by the persistent event store and the ledger).
 */
public record StockEvent(String eventId, StockEventType type, String medicineId, long quantity,
                         String department, String userId, String username, String batchId,
                         String batchNumber, String supplierId, LocalDate expiryDate, String reason,
                         String reference, Instant occurredAt, Instant submittedAt) {

    /** Throws {@link InvalidStockEventException} if the event is structurally invalid. */
    public void validate() {
        if (eventId == null || eventId.isBlank() || eventId.length() > 120) {
            throw new InvalidStockEventException("eventId is required (max 120 chars)");
        }
        if (type == null) {
            throw new InvalidStockEventException("type is required");
        }
        if (medicineId == null || medicineId.isBlank()) {
            throw new InvalidStockEventException("medicineId is required");
        }
        switch (type) {
            case CONSUMPTION -> {
                requirePositive();
                if (department == null || department.isBlank()) {
                    throw new InvalidStockEventException("department is required for consumption");
                }
            }
            case RECEIPT -> {
                requirePositive();
                if (batchNumber == null || batchNumber.isBlank()) {
                    throw new InvalidStockEventException("batchNumber is required for receipts");
                }
                if (expiryDate == null) {
                    throw new InvalidStockEventException("expiryDate is required for receipts");
                }
            }
            case ADJUSTMENT -> {
                if (quantity == 0) {
                    throw new InvalidStockEventException("adjustment quantity must not be 0");
                }
                requireBatch();
            }
            case WRITE_OFF -> {
                requirePositive();
                requireBatch();
            }
            default -> throw new InvalidStockEventException("unsupported type " + type);
        }
    }

    private void requirePositive() {
        if (quantity <= 0) {
            throw new InvalidStockEventException("quantity must be > 0");
        }
    }

    private void requireBatch() {
        if (batchId == null || batchId.isBlank()) {
            throw new InvalidStockEventException("batchId is required for " + type);
        }
    }

    public static Builder builder(String eventId, StockEventType type, String medicineId, long quantity) {
        return new Builder(eventId, type, medicineId, quantity);
    }

    /** Fluent builder (keeps call sites readable). */
    public static final class Builder {
        private final String eventId;
        private final StockEventType type;
        private final String medicineId;
        private final long quantity;
        private String department;
        private String userId;
        private String username;
        private String batchId;
        private String batchNumber;
        private String supplierId;
        private LocalDate expiryDate;
        private String reason;
        private String reference;
        private Instant occurredAt;

        private Builder(String eventId, StockEventType type, String medicineId, long quantity) {
            this.eventId = eventId;
            this.type = type;
            this.medicineId = medicineId;
            this.quantity = quantity;
        }

        public Builder department(String v) { this.department = v; return this; }
        public Builder user(String userId, String username) { this.userId = userId; this.username = username; return this; }
        public Builder batchId(String v) { this.batchId = v; return this; }
        public Builder batchNumber(String v) { this.batchNumber = v; return this; }
        public Builder supplierId(String v) { this.supplierId = v; return this; }
        public Builder expiryDate(LocalDate v) { this.expiryDate = v; return this; }
        public Builder reason(String v) { this.reason = v; return this; }
        public Builder reference(String v) { this.reference = v; return this; }
        public Builder occurredAt(Instant v) { this.occurredAt = v; return this; }

        public StockEvent build() {
            return new StockEvent(eventId, type, medicineId, quantity, department, userId, username, batchId,
                    batchNumber, supplierId, expiryDate, reason, reference, occurredAt, Instant.now());
        }
    }
}
