package com.smartmed.engine.os.events;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventTypesTest {

    @Test
    void eventResultShouldExposeFieldsAndSuccessStatus() {
        AllocationLine allocation = new AllocationLine(
                "B1", "BATCH-001", 10, LocalDate.now().plusMonths(3));

        EventResult result = new EventResult(
                "EVT-1", StockEventType.CONSUMPTION, "MED-1",
                EventStatus.COMPLETED, 10, 10, List.of(allocation),
                90, null, null, "worker-1", 1, 25, Instant.now());

        assertEquals("EVT-1", result.eventId());
        assertEquals(StockEventType.CONSUMPTION, result.type());
        assertEquals("MED-1", result.medicineId());
        assertEquals(EventStatus.COMPLETED, result.status());
        assertEquals(10, result.quantityRequested());
        assertEquals(10, result.quantityApplied());
        assertEquals(1, result.allocations().size());
        assertEquals(90, result.resultingTotal());
        assertEquals("worker-1", result.workerName());
        assertEquals(1, result.attempts());
        assertEquals(25, result.latencyMs());
        assertNotNull(result.completedAt());
        assertTrue(result.isSuccess());
    }

    @Test
    void failedEventResultShouldNotBeSuccessful() {
        EventResult result = new EventResult(
                "EVT-2", StockEventType.CONSUMPTION, "MED-1",
                EventStatus.FAILED, 10, 0, List.of(),
                100, "ERROR", "Failed", "worker-1", 2, 30, Instant.now());

        assertFalse(result.isSuccess());
    }

    @Test
    void eventStatusShouldIdentifyTerminalStates() {
        assertFalse(EventStatus.QUEUED.isTerminal());
        assertFalse(EventStatus.PROCESSING.isTerminal());
        assertTrue(EventStatus.COMPLETED.isTerminal());
        assertTrue(EventStatus.FAILED.isTerminal());
    }

    @Test
    void storedEventShouldExposeFields() {
        StoredEvent event = new StoredEvent(
                "EVT-1", EventStatus.FAILED, null, true, 3);

        assertEquals("EVT-1", event.eventId());
        assertEquals(EventStatus.FAILED, event.status());
        assertNull(event.result());
        assertTrue(event.retryableFailure());
        assertEquals(3, event.attempts());
    }

    @Test
    void allocationLineShouldExposeFields() {
        LocalDate expiry = LocalDate.now().plusMonths(4);
        AllocationLine line = new AllocationLine("B1", "BATCH-1", 20, expiry);

        assertEquals("B1", line.batchId());
        assertEquals("BATCH-1", line.batchNumber());
        assertEquals(20, line.quantity());
        assertEquals(expiry, line.expiryDate());
    }

    @Test
    void ledgerResultShouldExposeFields() {
        AllocationLine line = new AllocationLine(
                "B1", "BATCH-1", 5, LocalDate.now().plusMonths(2));

        LedgerResult result = new LedgerResult(List.of(line), 5, 95);

        assertEquals(1, result.allocations().size());
        assertEquals(5, result.quantityApplied());
        assertEquals(95, result.resultingTotal());
    }

    @Test
    void registerResultShouldExposeFields() {
        StoredEvent existing = new StoredEvent(
                "EVT-1", EventStatus.QUEUED, null, false, 1);

        RegisterResult result = new RegisterResult(false, existing);

        assertFalse(result.created());
        assertEquals(existing, result.existing());
    }

    @Test
    void transientExceptionShouldBeRetryable() {
        RuntimeException cause = new RuntimeException("Database unavailable");
        TransientStockException exception =
                new TransientStockException("Temporary failure", cause);

        assertEquals("Temporary failure", exception.getMessage());
        assertEquals("TRANSIENT_FAILURE", exception.getCode());
        assertTrue(exception.isRetryable());
        assertSame(cause, exception.getCause());
    }

    @Test
    void insufficientStockExceptionShouldNotBeRetryable() {
        InsufficientStockException exception =
                new InsufficientStockException("Not enough stock");

        assertEquals("INSUFFICIENT_STOCK", exception.getCode());
        assertEquals("Not enough stock", exception.getMessage());
        assertFalse(exception.isRetryable());
    }

    @Test
    void stockOperationExceptionShouldPreserveConstructorValues() {
        RuntimeException cause = new RuntimeException("Original cause");

        StockOperationException exception = new StockOperationException(
                "CUSTOM_ERROR", "Custom message", true, cause);

        assertEquals("CUSTOM_ERROR", exception.getCode());
        assertEquals("Custom message", exception.getMessage());
        assertTrue(exception.isRetryable());
        assertSame(cause, exception.getCause());
    }
}
