package com.smartmed.consumption;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.worker.SubmitOutcome;
import com.smartmed.inventory.StockEventService;
import com.smartmed.medicine.Medicine;
import com.smartmed.security.AuthUser;
import com.smartmed.security.Role;
import com.smartmed.support.TestProps;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;

class ConsumptionServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-15T10:00:00Z");
    private final AuthUser staff = new AuthUser("u1", "staff", "Asha", Role.PHARMACY_STAFF);
    private StockEventService events;
    private MedicineRepository medicines;
    private ConsumptionService service;
    private Medicine med;

    @BeforeEach void setUp() {
        events = mock(StockEventService.class);
        medicines = mock(MedicineRepository.class);
        service = new ConsumptionService(events, medicines, mock(MongoTemplate.class), TestProps.props(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        med = new Medicine();
        med.id = "m1";
        med.name = "Paracetamol";
        when(medicines.findById("m1")).thenReturn(Optional.of(med));
    }

    private static EventResult ok(String id, long total) {
        return new EventResult(id, StockEventType.CONSUMPTION, "m1", EventStatus.COMPLETED, 10, 10, List.of(), total,
                null, null, "w1", 1, 5, NOW);
    }

    @Test void validRequestBecomesAConsumptionEventWithCanonicalDepartment() {
        when(events.submit(any(), anyBoolean())).thenAnswer(i -> new StockEventService.Outcome(SubmitOutcome.ACCEPTED,
                EventStatus.COMPLETED, ok(((StockEvent) i.getArgument(0)).eventId(), 90), false));
        ConsumptionService.Result r = service.record(new ConsumptionRequest("m1", 10, "icu", null, null), null, staff);
        ArgumentCaptor<StockEvent> cap = ArgumentCaptor.forClass(StockEvent.class);
        verify(events).submit(cap.capture(), eq(true));
        StockEvent e = cap.getValue();
        assertEquals(StockEventType.CONSUMPTION, e.type());
        assertEquals("ICU", e.department(), "department is normalised to the configured spelling");
        assertEquals("u1", e.userId());
        assertTrue(e.eventId().startsWith("consume-"));
        assertFalse(r.duplicate());
    }

    @Test void idempotencyKeyBecomesTheEventIdAndDuplicatesAreFlagged() {
        when(events.submit(any(), anyBoolean())).thenReturn(new StockEventService.Outcome(SubmitOutcome.DUPLICATE,
                EventStatus.COMPLETED, ok("key-1", 90), false));
        ConsumptionService.Result r = service.record(new ConsumptionRequest("m1", 10, "ICU", null, "body-id"), "key-1", staff);
        ArgumentCaptor<StockEvent> cap = ArgumentCaptor.forClass(StockEvent.class);
        verify(events).submit(cap.capture(), anyBoolean());
        assertEquals("key-1", cap.getValue().eventId(), "header wins over body");
        assertTrue(r.duplicate());
    }

    @Test void unknownInactiveMedicineAndBadInputAreRejectedBeforeTheEngine() {
        ApiException unknown = assertThrows(ApiException.class, () -> service.record(new ConsumptionRequest("nope", 1, "ICU", null, null), null, staff));
        assertEquals(HttpStatus.NOT_FOUND, unknown.getStatus());
        med.active = false;
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertThrows(ApiException.class,
                () -> service.record(new ConsumptionRequest("m1", 1, "ICU", null, null), null, staff)).getStatus());
        med.active = true;
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.record(new ConsumptionRequest("m1", 1, "Cafeteria", null, null), null, staff)).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.record(new ConsumptionRequest("m1", 1, "ICU", NOW.plusSeconds(3600), null), null, staff)).getStatus());
        verify(events, never()).submit(any(), anyBoolean());
    }

    @Test void insufficientStockSurfacesAs422() {
        EventResult failed = new EventResult("e", StockEventType.CONSUMPTION, "m1", EventStatus.FAILED, 500, 0, List.of(), -1,
                "INSUFFICIENT_STOCK", "only 90 available", "w1", 1, 3, NOW);
        when(events.submit(any(), anyBoolean())).thenReturn(new StockEventService.Outcome(SubmitOutcome.ACCEPTED,
                EventStatus.FAILED, failed, false));
        ApiException ex = assertThrows(ApiException.class, () -> service.record(new ConsumptionRequest("m1", 500, "ICU", null, null), null, staff));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        assertEquals("INSUFFICIENT_STOCK", ex.getCode());
    }

    @Test void uploadSheetProcessesValidRowsAndReportsFailuresIndependently() {
        String csv = "Medicine,Quantity,Department\n"
                + "m1,10,ICU\n"
                + "m1,badqty,ICU\n"
                + "unknownMed,5,Emergency\n";
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "sheet.csv", "text/csv", csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        when(events.submit(any(), anyBoolean())).thenAnswer(i -> new StockEventService.Outcome(SubmitOutcome.ACCEPTED,
                EventStatus.COMPLETED, ok(((StockEvent) i.getArgument(0)).eventId(), 90), false));

        ConsumptionUploadResult res = service.uploadSheet(file, staff);
        assertEquals(3, res.totalRows());
        assertEquals(1, res.successfulRows());
        assertEquals(2, res.failedRows());
        assertEquals(10, res.totalQuantityRecorded());

        assertEquals("COMPLETED", res.rows().get(0).status());
        assertEquals("FAILED", res.rows().get(1).status());
        assertEquals("INVALID_QUANTITY", res.rows().get(1).errorCode());
        assertEquals("FAILED", res.rows().get(2).status());
        assertEquals("NOT_FOUND", res.rows().get(2).errorCode());
    }

    @Test void generateTemplateReturnsCsvWithHeadersAndQuotesCommas() {
        med.name = "Paracetamol, 500mg";
        when(medicines.findByActiveTrue()).thenReturn(List.of(med));
        byte[] template = service.generateTemplate();
        String str = new String(template, java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(str.contains("Medicine,Quantity,Department,Date"));
        assertTrue(str.contains("\"Paracetamol, 500mg\""));
    }
}
