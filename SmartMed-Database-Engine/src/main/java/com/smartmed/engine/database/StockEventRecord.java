package com.smartmed.engine.database;

import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Technical collection STOCK_EVENTS: durable event status + idempotency. The {@code _id} IS the event id,
 * so MongoDB's primary-key uniqueness is the database-backed duplicate detector.
 */
@Document("stock_events")
@CompoundIndex(name = "status_submitted", def = "{'status': 1, 'submittedAt': -1}")
public class StockEventRecord {

    public static class AllocationDoc {
        public String batchId;
        public String batchNumber;
        public long quantity;
        public LocalDate expiryDate;
    }

    @Id
    public String eventId;
    public StockEventType type;
    @Indexed
    public String medicineId;
    public long quantity;
    public String department;
    public String userId;
    public String username;
    public String batchId;
    public String batchNumber;
    public String supplierId;
    public LocalDate expiryDate;
    public String reason;
    public String reference;
    public Instant occurredAt;
    public Instant submittedAt;

    public EventStatus status = EventStatus.QUEUED;
    public int attempts;
    public boolean retryableFailure;
    public int duplicateCount;
    public String workerName;
    public Instant startedAt;
    public Instant completedAt;
    public long latencyMs;
    public long quantityApplied;
    public long resultingTotal;
    public String errorCode;
    public String errorMessage;
    public List<AllocationDoc> allocations;

    public StockEvent toEvent() {
        return new StockEvent(eventId, type, medicineId, quantity, department, userId, username, batchId, batchNumber,
                supplierId, expiryDate, reason, reference, occurredAt, submittedAt);
    }

    public static StockEventRecord from(StockEvent e) {
        StockEventRecord r = new StockEventRecord();
        r.eventId = e.eventId();
        r.type = e.type();
        r.medicineId = e.medicineId();
        r.quantity = e.quantity();
        r.department = e.department();
        r.userId = e.userId();
        r.username = e.username();
        r.batchId = e.batchId();
        r.batchNumber = e.batchNumber();
        r.supplierId = e.supplierId();
        r.expiryDate = e.expiryDate();
        r.reason = e.reason();
        r.reference = e.reference();
        r.occurredAt = e.occurredAt();
        r.submittedAt = e.submittedAt();
        return r;
    }
}
