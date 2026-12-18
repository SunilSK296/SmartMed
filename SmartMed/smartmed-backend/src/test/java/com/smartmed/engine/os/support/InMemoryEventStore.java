package com.smartmed.engine.os.support;

import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.EventStore;
import com.smartmed.engine.os.events.RegisterResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StoredEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Test double of the Mongo event store (unique-key insert-if-absent semantics). */
public class InMemoryEventStore implements EventStore {

    static final class Rec {
        final StockEvent event;
        volatile EventStatus status = EventStatus.QUEUED;
        volatile EventResult result;
        volatile boolean retryable;
        volatile int attempts;
        final AtomicInteger duplicates = new AtomicInteger();

        Rec(StockEvent e) {
            this.event = e;
        }

        StoredEvent view() {
            return new StoredEvent(event.eventId(), status, result, retryable, attempts);
        }
    }

    private final Map<String, Rec> records = new ConcurrentHashMap<>();
    private final AtomicInteger registerCalls = new AtomicInteger();

    public int registerCalls() {
        return registerCalls.get();
    }

    @Override
    public RegisterResult register(StockEvent event) {
        registerCalls.incrementAndGet();
        boolean[] created = {false};
        records.compute(event.eventId(), (id, existing) -> {
            if (existing == null) {
                created[0] = true;
                return new Rec(event);
            }
            if (existing.status == EventStatus.FAILED && existing.retryable) {
                created[0] = true;
                Rec fresh = new Rec(event);
                return fresh;
            }
            return existing;
        });
        return new RegisterResult(created[0], created[0] ? null : records.get(event.eventId()).view());
    }

    @Override public void markProcessing(String id, String worker, int attempt) {
        Rec r = records.get(id);
        r.status = EventStatus.PROCESSING;
        r.attempts = attempt;
    }

    @Override public void markRetry(String id, int attempt, String error) {
        Rec r = records.get(id);
        r.status = EventStatus.QUEUED;
        r.attempts = attempt;
    }

    @Override public void markCompleted(EventResult result) {
        Rec r = records.get(result.eventId());
        r.result = result;
        r.status = EventStatus.COMPLETED;
    }

    @Override public void markFailed(EventResult result, boolean retryable) {
        Rec r = records.get(result.eventId());
        r.result = result;
        r.retryable = retryable;
        r.status = EventStatus.FAILED;
    }

    @Override public void recordDuplicate(String id) {
        Rec r = records.get(id);
        if (r != null) {
            r.duplicates.incrementAndGet();
        }
    }

    @Override public List<StockEvent> findRecoverable(int limit) {
        List<StockEvent> out = new ArrayList<>();
        for (Rec r : records.values()) {
            if (!r.status.isTerminal() && out.size() < limit) {
                out.add(r.event);
            }
        }
        return out;
    }

    @Override public Optional<StoredEvent> find(String id) {
        return Optional.ofNullable(records.get(id)).map(Rec::view);
    }

    public int duplicatesOf(String id) {
        return records.get(id).duplicates.get();
    }

    public EventStatus statusOf(String id) {
        return records.get(id).status;
    }
}
