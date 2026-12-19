package com.smartmed.engine.database.service;

import com.smartmed.engine.database.StockEventRecord;
import com.smartmed.engine.os.events.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MongoEventStoreTest {

    private MongoTemplate mongo;
    private MongoEventStore store;

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        store = new MongoEventStore(mongo);
    }

    private StockEvent createEvent() {
        return StockEvent.builder(
                "event-1", StockEventType.CONSUMPTION, "medicine-1", 5)
                .department("Emergency")
                .user("user-1", "Test User")
                .build();
    }

    private StockEventRecord createRecord() {
        return StockEventRecord.from(createEvent());
    }

    private EventResult createResult(EventStatus status) {
        return new EventResult(
                "event-1",
                StockEventType.CONSUMPTION,
                "medicine-1",
                status,
                5,
                5,
                List.of(),
                20,
                null,
                null,
                "worker-1",
                1,
                100,
                Instant.now()
        );
    }

    @Test
    void shouldRegisterNewEvent() {
        doReturn(createRecord()).when(mongo).insert(any(StockEventRecord.class));

        RegisterResult result = store.register(createEvent());

        assertTrue(result.created());
        assertNull(result.existing());
        verify(mongo).insert(any(StockEventRecord.class));
    }

    @Test
    void shouldDetectDuplicateEvent() {
        StockEventRecord existing = createRecord();
        existing.status = EventStatus.QUEUED;

        doThrow(new DuplicateKeyException("Duplicate event"))
                .when(mongo).insert(any(StockEventRecord.class));

        when(mongo.findById("event-1", StockEventRecord.class))
                .thenReturn(existing);

        RegisterResult result = store.register(createEvent());

        assertFalse(result.created());
        assertNotNull(result.existing());
        assertEquals(EventStatus.QUEUED, result.existing().status());
    }

    @Test
    void shouldMarkEventAsProcessing() {
        store.markProcessing("event-1", "worker-1", 2);

        verify(mongo).updateFirst(
                any(Query.class),
                any(Update.class),
                eq(StockEventRecord.class)
        );
    }

    @Test
    void shouldMarkEventForRetry() {
        store.markRetry("event-1", 2, "Temporary database error");

        verify(mongo).updateFirst(
                any(Query.class),
                any(Update.class),
                eq(StockEventRecord.class)
        );
    }

    @Test
    void shouldMarkEventAsCompleted() {
        store.markCompleted(createResult(EventStatus.COMPLETED));

        verify(mongo).updateFirst(
                any(Query.class),
                any(Update.class),
                eq(StockEventRecord.class)
        );
    }

    @Test
    void shouldMarkEventAsFailed() {
        EventResult failed = new EventResult(
                "event-1",
                StockEventType.CONSUMPTION,
                "medicine-1",
                EventStatus.FAILED,
                5,
                0,
                List.of(),
                20,
                "STOCK_ERROR",
                "Insufficient stock",
                "worker-1",
                2,
                150,
                Instant.now()
        );

        store.markFailed(failed, true);

        verify(mongo).updateFirst(
                any(Query.class),
                any(Update.class),
                eq(StockEventRecord.class)
        );
    }

    @Test
    void shouldRecordDuplicateEvent() {
        store.recordDuplicate("event-1");

        verify(mongo).updateFirst(
                any(Query.class),
                any(Update.class),
                eq(StockEventRecord.class)
        );
    }

    @Test
    void shouldFindRecoverableEvents() {
        StockEventRecord record = createRecord();
        record.status = EventStatus.QUEUED;

        when(mongo.find(any(Query.class), eq(StockEventRecord.class)))
                .thenReturn(List.of(record));

        List<StockEvent> events = store.findRecoverable(10);

        assertEquals(1, events.size());
        assertEquals("event-1", events.get(0).eventId());
        assertEquals("medicine-1", events.get(0).medicineId());
    }

    @Test
    void shouldReturnStoredEventWhenFound() {
        StockEventRecord record = createRecord();
        record.status = EventStatus.QUEUED;

        when(mongo.findById("event-1", StockEventRecord.class))
                .thenReturn(record);

        Optional<StoredEvent> result = store.find("event-1");

        assertTrue(result.isPresent());
        assertEquals("event-1", result.get().eventId());
        assertEquals(EventStatus.QUEUED, result.get().status());
    }

    @Test
    void shouldReturnEmptyWhenEventDoesNotExist() {
        when(mongo.findById("missing-event", StockEventRecord.class))
                .thenReturn(null);

        Optional<StoredEvent> result = store.find("missing-event");

        assertTrue(result.isEmpty());
    }

    @Test
    void shouldConvertCompletedRecordToEventResult() {
        StockEventRecord record = createRecord();
        record.status = EventStatus.COMPLETED;
        record.quantityApplied = 5;
        record.resultingTotal = 20;
        record.attempts = 1;
        record.workerName = "worker-1";
        record.completedAt = Instant.now();

        EventResult result = MongoEventStore.toResult(record);

        assertEquals("event-1", result.eventId());
        assertEquals(EventStatus.COMPLETED, result.status());
        assertEquals(5, result.quantityApplied());
        assertEquals(20, result.resultingTotal());
        assertTrue(result.isSuccess());
    }

    @Test
    void shouldConvertFailedRecordToStoredEventWithResult() {
        StockEventRecord record = createRecord();
        record.status = EventStatus.FAILED;
        record.errorCode = "STOCK_ERROR";
        record.errorMessage = "Insufficient stock";
        record.attempts = 2;

        when(mongo.findById("event-1", StockEventRecord.class))
                .thenReturn(record);

        Optional<StoredEvent> result = store.find("event-1");

        assertTrue(result.isPresent());
        assertEquals(EventStatus.FAILED, result.get().status());
        assertNotNull(result.get().result());
        assertEquals("STOCK_ERROR", result.get().result().errorCode());
    }
}
