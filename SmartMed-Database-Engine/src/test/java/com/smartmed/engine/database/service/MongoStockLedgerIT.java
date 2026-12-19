package com.smartmed.engine.database.service;

import com.smartmed.SmartMedApplication;
import com.smartmed.batch.StockBatch;
import com.smartmed.consumption.ConsumptionAllocation;
import com.smartmed.consumption.ConsumptionLog;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.engine.os.events.*;
import com.smartmed.engine.database.transaction.TransactionalExecutor;
import com.smartmed.engine.database.transaction.FailureInjector;
import com.smartmed.engine.database.transaction.InjectedFailureException;
import com.smartmed.medicine.Medicine;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
    classes = SmartMedApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@Testcontainers
class MongoStockLedgerIT {

    @Container
    static final MongoDBContainer MONGO =
        new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    @DynamicPropertySource
    static void configureMongo(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", MONGO::getReplicaSetUrl);
        registry.add("smartmed.database.transactions", () -> "false");
        registry.add("smartmed.seed.enabled", () -> "false");
    }

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private MongoStockLedger ledger;

    @Autowired
    private TransactionalExecutor tx;

    @Autowired
    private FailureInjector failureInjector;

    private Medicine medicine;
    private LocalDate today;

    @BeforeEach
    void cleanDatabase() {
        mongo.dropCollection(Medicine.class);
        mongo.dropCollection(StockBatch.class);
        mongo.dropCollection(ConsumptionAllocation.class);
        mongo.dropCollection(ConsumptionLog.class);

        today = LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));

        medicine = new Medicine();
        medicine.code = "LEDGER-TEST-001";
        medicine.name = "Ledger Test Medicine";
        medicine.genericName = "Test Generic";
        medicine.typeId = "TEST-TYPE";
        medicine.form = "Tablet";
        medicine.strength = "500mg";
        medicine.unit = "tablet";
        medicine.reorderLevel = 10;
        medicine.criticalLevel = 5;
        medicine.criticality = Criticality.MEDIUM;
        medicine.unitCost = 10.0;
        medicine.totalQuantity = 0;
        medicine.avgDailyConsumption = 2.0;
        medicine.active = true;
        medicine.demo = false;
        medicine = mongo.insert(medicine);
    }

    private StockBatch createBatch(
        String batchNumber,
        long quantity,
        LocalDate expiryDate,
        LocalDate receivedDate
    ) {
        StockBatch batch = new StockBatch();
        batch.medicineId = medicine.id;
        batch.batchNumber = batchNumber;
        batch.quantity = quantity;
        batch.initialQuantity = quantity;
        batch.expiryDate = expiryDate;
        batch.receivedDate = receivedDate;
        batch.demo = false;
        batch = mongo.insert(batch);
        return batch;
    }

    private void setMedicineTotal(long total) {
        Medicine current = mongo.findById(medicine.id, Medicine.class);
        current.totalQuantity = total;
        mongo.save(current);
    }

    private StockEvent consumption(String eventId, long quantity) {
        return StockEvent.builder(
            eventId,
            StockEventType.CONSUMPTION,
            medicine.id,
            quantity
        ).department("Emergency").user("test-user", "Test User").build();
    }

    @Test
    void shouldAllocateConsumptionUsingFefoOrder() {
        StockBatch earliest = createBatch(
            "BATCH-EARLY", 10, today.plusDays(10), today.minusDays(10)
        );
        StockBatch later = createBatch(
            "BATCH-LATER", 20, today.plusDays(30), today.minusDays(5)
        );
        createBatch(
            "BATCH-EXPIRED", 50, today.minusDays(1), today.minusDays(30)
        );
        setMedicineTotal(80);

        LedgerResult result = ledger.apply(consumption("FEFO-001", 15));

        assertEquals(15, result.quantityApplied());
        assertEquals(15, result.allocations().stream()
            .mapToLong(AllocationLine::quantity).sum());
        assertEquals(2, result.allocations().size());

        assertEquals("BATCH-EARLY", result.allocations().get(0).batchNumber());
        assertEquals(10, result.allocations().get(0).quantity());
        assertEquals("BATCH-LATER", result.allocations().get(1).batchNumber());
        assertEquals(5, result.allocations().get(1).quantity());

        assertEquals(0, mongo.findById(earliest.id, StockBatch.class).quantity);
        assertEquals(15, mongo.findById(later.id, StockBatch.class).quantity);

        Medicine updated = mongo.findById(medicine.id, Medicine.class);
        assertEquals(65, updated.totalQuantity);

        assertEquals(1, mongo.count(
            org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("eventId").is("FEFO-001")
            ), ConsumptionLog.class
        ));
    }

    @Test
    void shouldNotApplySameConsumptionEventTwice() {
        StockBatch batch = createBatch(
            "BATCH-IDEMPOTENT", 30, today.plusDays(20), today.minusDays(2)
        );
        setMedicineTotal(30);

        StockEvent event = consumption("IDEMPOTENT-001", 8);

        LedgerResult first = ledger.apply(event);
        LedgerResult second = ledger.apply(event);

        assertEquals(8, first.quantityApplied());
        assertEquals(first.quantityApplied(), second.quantityApplied());
        assertEquals(first.resultingTotal(), second.resultingTotal());

        StockBatch updatedBatch = mongo.findById(batch.id, StockBatch.class);
        assertEquals(22, updatedBatch.quantity);

        Medicine updatedMedicine = mongo.findById(medicine.id, Medicine.class);
        assertEquals(22, updatedMedicine.totalQuantity);

        assertEquals(1, mongo.count(
            org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("eventId")
                    .is("IDEMPOTENT-001")
            ), ConsumptionLog.class
        ));
    }

    @Test
    void shouldRejectConsumptionWhenUnexpiredStockIsInsufficient() {
        StockBatch batch = createBatch(
            "BATCH-LOW", 5, today.plusDays(10), today.minusDays(1)
        );
        createBatch(
            "BATCH-EXPIRED-ONLY", 50, today.minusDays(2), today.minusDays(20)
        );
        setMedicineTotal(55);

        assertThrows(
            InsufficientStockException.class,
            () -> ledger.apply(consumption("INSUFFICIENT-001", 10))
        );

        assertEquals(5, mongo.findById(batch.id, StockBatch.class).quantity);
        assertEquals(55, mongo.findById(medicine.id, Medicine.class).totalQuantity);

        assertEquals(0, mongo.count(
            org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("eventId")
                    .is("INSUFFICIENT-001")
            ), ConsumptionAllocation.class
        ));
    }

    @Test
    void shouldCreateNewBatchWhenStockIsReceived() {
        StockEvent receipt = StockEvent.builder(
            "RECEIPT-001",
            StockEventType.RECEIPT,
            medicine.id,
            40
        )
        .batchNumber("RECEIVED-BATCH-001")
        .expiryDate(today.plusDays(90))
        .reason("Integration test receipt")
        .build();

        LedgerResult result = ledger.apply(receipt);

        assertEquals(40, result.quantityApplied());
        assertEquals(40, result.resultingTotal());

        List<StockBatch> batches = mongo.findAll(StockBatch.class);
        assertEquals(1, batches.size());
        assertEquals("RECEIVED-BATCH-001", batches.get(0).batchNumber);
        assertEquals(40, batches.get(0).quantity);

        assertEquals(40, mongo.findById(medicine.id, Medicine.class).totalQuantity);
    }

    @Test
    void shouldApplyPositiveAdjustmentToBatch() {
        StockBatch batch = createBatch(
            "BATCH-ADJUST", 20, today.plusDays(30), today.minusDays(2)
        );
        setMedicineTotal(20);

        StockEvent adjustment = StockEvent.builder(
            "ADJUST-001",
            StockEventType.ADJUSTMENT,
            medicine.id,
            5
        )
        .batchId(batch.id)
        .reason("Stock correction")
        .build();

        LedgerResult result = ledger.apply(adjustment);

        assertEquals(5, result.quantityApplied());
        assertEquals(25, result.resultingTotal());
        assertEquals(25, mongo.findById(batch.id, StockBatch.class).quantity);
        assertEquals(25, mongo.findById(medicine.id, Medicine.class).totalQuantity);
    }

    @Test
    void shouldWriteOffStockWithoutAllowingNegativeQuantity() {
        StockBatch batch = createBatch(
            "BATCH-WRITEOFF", 20, today.plusDays(30), today.minusDays(2)
        );
        setMedicineTotal(20);

        StockEvent writeOff = StockEvent.builder(
            "WRITEOFF-001",
            StockEventType.WRITE_OFF,
            medicine.id,
            6
        )
        .batchId(batch.id)
        .reason("Damaged stock")
        .build();

        LedgerResult result = ledger.apply(writeOff);

        StockBatch updatedBatch = mongo.findById(batch.id, StockBatch.class);

        assertEquals(6, result.quantityApplied());
        assertEquals(14, updatedBatch.quantity);
        assertEquals(6, updatedBatch.writtenOffQuantity);
        assertEquals(14, mongo.findById(medicine.id, Medicine.class).totalQuantity);

        StockEvent excessiveWriteOff = StockEvent.builder(
            "WRITEOFF-002",
            StockEventType.WRITE_OFF,
            medicine.id,
            50
        )
        .batchId(batch.id)
        .reason("Excessive write-off test")
        .build();

        assertThrows(
            InsufficientStockException.class,
            () -> ledger.apply(excessiveWriteOff)
        );

        assertEquals(14, mongo.findById(batch.id, StockBatch.class).quantity);
        assertEquals(14, mongo.findById(medicine.id, Medicine.class).totalQuantity);
    }

    @Test
    void shouldExposeTransactionModeUsedByTestContext() {
        assertFalse(tx.enabled(),
            "This test class explicitly disables MongoDB transactions to exercise journal-based behavior");
    }

    @Test
    void shouldRestoreStockWhenFailureOccursAfterFirstBatchDeduction() {
        StockBatch earliest = createBatch(
            "BATCH-FAIL-EARLY", 10, today.plusDays(10), today.minusDays(10)
        );
        StockBatch later = createBatch(
            "BATCH-FAIL-LATER", 20, today.plusDays(30), today.minusDays(5)
        );
        setMedicineTotal(30);

        String eventId = "FAILURE-RECOVERY-001";
        failureInjector.arm(eventId, 1);

        try {
            assertThrows(
                InjectedFailureException.class,
                () -> ledger.apply(consumption(eventId, 15))
            );
        } finally {
            failureInjector.disarm(eventId);
        }

        assertEquals(10, mongo.findById(earliest.id, StockBatch.class).quantity);
        assertEquals(20, mongo.findById(later.id, StockBatch.class).quantity);
        assertEquals(30, mongo.findById(medicine.id, Medicine.class).totalQuantity);

        assertEquals(0, mongo.count(
            org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("eventId").is(eventId)
            ), ConsumptionAllocation.class
        ));

        assertEquals(0, mongo.count(
            org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("eventId").is(eventId)
            ), ConsumptionLog.class
        ));
    }
}







