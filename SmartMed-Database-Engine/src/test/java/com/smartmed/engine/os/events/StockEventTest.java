package com.smartmed.engine.os.events;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class StockEventTest {

    private StockEvent.Builder validConsumption() {
        return StockEvent.builder(
                "EVT-001",
                StockEventType.CONSUMPTION,
                "MED-001",
                5
        ).department("Emergency");
    }

    @Test
    void validConsumptionShouldPassValidation() {
        assertDoesNotThrow(() -> validConsumption().build().validate());
    }

    @Test
    void validReceiptShouldPassValidation() {
        StockEvent event = StockEvent.builder(
                "EVT-002", StockEventType.RECEIPT, "MED-001", 10
        ).batchNumber("BATCH-001")
         .expiryDate(LocalDate.now().plusMonths(6))
         .build();

        assertDoesNotThrow(event::validate);
    }

    @Test
    void missingEventIdShouldFail() {
        StockEvent event = StockEvent.builder(
                "", StockEventType.CONSUMPTION, "MED-001", 5
        ).department("Emergency").build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void missingMedicineIdShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-003", StockEventType.CONSUMPTION, " ", 5
        ).department("Emergency").build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void zeroConsumptionQuantityShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-004", StockEventType.CONSUMPTION, "MED-001", 0
        ).department("Emergency").build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void missingDepartmentShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-005", StockEventType.CONSUMPTION, "MED-001", 5
        ).build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void missingReceiptBatchNumberShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-006", StockEventType.RECEIPT, "MED-001", 10
        ).expiryDate(LocalDate.now().plusMonths(6)).build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void missingReceiptExpiryDateShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-007", StockEventType.RECEIPT, "MED-001", 10
        ).batchNumber("BATCH-001").build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void zeroAdjustmentQuantityShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-008", StockEventType.ADJUSTMENT, "MED-001", 0
        ).batchId("BATCH-001").build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void missingAdjustmentBatchShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-009", StockEventType.ADJUSTMENT, "MED-001", 5
        ).build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void missingWriteOffBatchShouldFail() {
        StockEvent event = StockEvent.builder(
                "EVT-010", StockEventType.WRITE_OFF, "MED-001", 5
        ).build();

        assertThrows(InvalidStockEventException.class, event::validate);
    }

    @Test
    void builderShouldGenerateSubmittedAt() {
        StockEvent event = validConsumption().build();

        assertNotNull(event.submittedAt());
    }
}
