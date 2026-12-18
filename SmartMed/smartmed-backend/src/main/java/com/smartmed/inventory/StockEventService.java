package com.smartmed.inventory;

import com.smartmed.common.ApiException;
import com.smartmed.config.AppProperties;
import com.smartmed.engine.database.StockEventRecord;
import com.smartmed.engine.database.service.MongoEventStore;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.InvalidStockEventException;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.engine.os.worker.SubmitOutcome;
import com.smartmed.engine.os.worker.SubmitResult;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

/**
 * Bridge between request threads and the E1 concurrency engine. {@link #submit} either waits for the
 * event to finish (default, bounded by {@code smartmed.engine.request-wait-ms}) or returns immediately.
 */
@Service
public class StockEventService {

    /** What the caller learns about a submitted event. */
    public record Outcome(SubmitOutcome submit, EventStatus status, EventResult result, boolean waitedOut) {
        public boolean finished() {
            return result != null && result.status().isTerminal();
        }
    }

    private final StockEngine engine;
    private final MongoTemplate mongo;
    private final long waitMs;

    public StockEventService(StockEngine engine, MongoTemplate mongo, AppProperties props) {
        this.engine = engine;
        this.mongo = mongo;
        this.waitMs = props.engine().requestWaitMs();
    }

    public Outcome submit(StockEvent event, boolean wait) {
        SubmitResult s;
        try {
            s = engine.submit(event);
        } catch (InvalidStockEventException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        if (s.outcome() == SubmitOutcome.QUEUE_FULL) {
            throw ApiException.unavailable("QUEUE_FULL", "The stock queue is full - please retry in a moment");
        }
        if (!wait) {
            return new Outcome(s.outcome(), s.currentStatus(), null, false);
        }
        return await(s.outcome(), s.currentStatus(), s.future());
    }

    private Outcome await(SubmitOutcome outcome, EventStatus current, CompletableFuture<EventResult> f) {
        try {
            EventResult r = f.get(waitMs, TimeUnit.MILLISECONDS);
            return new Outcome(outcome, r == null ? current : r.status(), r, false);
        } catch (TimeoutException te) {
            return new Outcome(outcome, current, null, true);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return new Outcome(outcome, current, null, true);
        } catch (ExecutionException ee) {
            throw ApiException.unavailable("ENGINE_ERROR", "Stock engine error: " + ee.getCause());
        }
    }

    /** Translates a failed engine result into the appropriate HTTP error. */
    public static void throwIfFailed(EventResult r) {
        if (r == null || r.status() != EventStatus.FAILED) {
            return;
        }
        String code = r.errorCode() == null ? "FAILED" : r.errorCode();
        switch (code) {
            case "INSUFFICIENT_STOCK" -> throw ApiException.unprocessable(code, r.errorMessage());
            case "INVALID_EVENT" -> throw ApiException.badRequest(r.errorMessage());
            case "QUEUE_FULL", "LOCK_TIMEOUT", "TRANSIENT_FAILURE", "PARTITION_HALTED", "ENGINE_STOPPED" ->
                    throw ApiException.unavailable(code, r.errorMessage());
            default -> throw ApiException.unprocessable(code, r.errorMessage());
        }
    }

    public StockEventRecord get(String eventId) {
        StockEventRecord r = mongo.findById(eventId, StockEventRecord.class);
        if (r == null) {
            throw ApiException.notFound("Stock event", eventId);
        }
        return r;
    }

    public Page<StockEventRecord> list(String status, String type, String medicineId, Pageable pageable) {
        Document f = new Document();
        if (status != null && !status.isBlank()) {
            f.append("status", status.toUpperCase());
        }
        if (type != null && !type.isBlank()) {
            f.append("type", type.toUpperCase());
        }
        if (medicineId != null && !medicineId.isBlank()) {
            f.append("medicineId", medicineId);
        }
        return Pages.find(mongo, f, pageable, StockEventRecord.class);
    }

    public static EventResult resultOf(StockEventRecord r) {
        return MongoEventStore.toResult(r);
    }
}
