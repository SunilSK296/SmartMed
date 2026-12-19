package com.smartmed.engine.database.service;

import com.smartmed.engine.database.StockEventRecord;
import com.smartmed.engine.database.StockEventRecord.AllocationDoc;
import com.smartmed.engine.os.events.AllocationLine;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.EventStore;
import com.smartmed.engine.os.events.RegisterResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StoredEvent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Durable event status and database-backed idempotency. {@code register} is an atomic insert whose
 * primary key is the event id: concurrent submissions of the same id cannot both succeed.
 */
@Component
public class MongoEventStore implements EventStore {

    private final MongoTemplate mongo;

    public MongoEventStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public RegisterResult register(StockEvent event) {
        try {
            mongo.insert(StockEventRecord.from(event));
            return new RegisterResult(true, null);
        } catch (DuplicateKeyException dup) {
            StockEventRecord existing = mongo.findById(event.eventId(), StockEventRecord.class);
            if (existing != null && existing.status == EventStatus.FAILED && existing.retryableFailure) {
                Query q = Query.query(Criteria.where("_id").is(event.eventId())
                        .and("status").is(EventStatus.FAILED).and("retryableFailure").is(true));
                Update u = new Update().set("status", EventStatus.QUEUED).set("retryableFailure", false)
                        .set("attempts", 0).set("submittedAt", Instant.now()).unset("errorCode").unset("errorMessage")
                        .unset("completedAt");
                if (mongo.updateFirst(q, u, StockEventRecord.class).getModifiedCount() == 1) {
                    return new RegisterResult(true, null);
                }
                existing = mongo.findById(event.eventId(), StockEventRecord.class);
            }
            return new RegisterResult(false, existing == null ? null : toStored(existing));
        }
    }

    @Override
    public void markProcessing(String eventId, String workerName, int attempt) {
        update(eventId, new Update().set("status", EventStatus.PROCESSING).set("workerName", workerName)
                .set("attempts", attempt).set("startedAt", Instant.now()));
    }

    @Override
    public void markRetry(String eventId, int attempt, String error) {
        update(eventId, new Update().set("status", EventStatus.QUEUED).set("attempts", attempt)
                .set("errorMessage", error));
    }

    @Override
    public void markCompleted(EventResult r) {
        Update u = new Update().set("status", EventStatus.COMPLETED).set("attempts", r.attempts())
                .set("workerName", r.workerName()).set("completedAt", r.completedAt()).set("latencyMs", r.latencyMs())
                .set("quantityApplied", r.quantityApplied()).set("resultingTotal", r.resultingTotal())
                .set("retryableFailure", false).unset("errorCode").unset("errorMessage");
        if (r.allocations() != null) {
            u.set("allocations", r.allocations().stream().map(l -> {
                AllocationDoc d = new AllocationDoc();
                d.batchId = l.batchId();
                d.batchNumber = l.batchNumber();
                d.quantity = l.quantity();
                d.expiryDate = l.expiryDate();
                return d;
            }).toList());
        }
        update(r.eventId(), u);
    }

    @Override
    public void markFailed(EventResult r, boolean retryable) {
        update(r.eventId(), new Update().set("status", EventStatus.FAILED).set("attempts", r.attempts())
                .set("workerName", r.workerName()).set("completedAt", r.completedAt()).set("latencyMs", r.latencyMs())
                .set("errorCode", r.errorCode()).set("errorMessage", r.errorMessage())
                .set("retryableFailure", retryable));
    }

    @Override
    public void recordDuplicate(String eventId) {
        update(eventId, new Update().inc("duplicateCount", 1));
    }

    @Override
    public List<StockEvent> findRecoverable(int limit) {
        Query q = Query.query(Criteria.where("status").in(EventStatus.QUEUED, EventStatus.PROCESSING))
                .limit(limit).with(org.springframework.data.domain.Sort.by("submittedAt"));
        return mongo.find(q, StockEventRecord.class).stream().map(StockEventRecord::toEvent).toList();
    }

    @Override
    public Optional<StoredEvent> find(String eventId) {
        return Optional.ofNullable(mongo.findById(eventId, StockEventRecord.class)).map(MongoEventStore::toStored);
    }

    private void update(String eventId, Update u) {
        mongo.updateFirst(Query.query(Criteria.where("_id").is(eventId)), u, StockEventRecord.class);
    }

    /** Rebuilds the engine-level result from the persisted record (for duplicate replies and the events API). */
    public static EventResult toResult(StockEventRecord r) {
        List<AllocationLine> lines = r.allocations == null ? List.of()
                : r.allocations.stream().map(a -> new AllocationLine(a.batchId, a.batchNumber, a.quantity, a.expiryDate)).toList();
        return new EventResult(r.eventId, r.type, r.medicineId, r.status, r.quantity, r.quantityApplied, lines,
                r.resultingTotal, r.errorCode, r.errorMessage, r.workerName, r.attempts, r.latencyMs, r.completedAt);
    }

    private static StoredEvent toStored(StockEventRecord r) {
        EventResult result = r.status.isTerminal() ? toResult(r) : null;
        return new StoredEvent(r.eventId, r.status, result, r.retryableFailure, r.attempts);
    }
}
