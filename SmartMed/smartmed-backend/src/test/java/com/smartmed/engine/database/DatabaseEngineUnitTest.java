package com.smartmed.engine.database;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.smartmed.batch.StockBatch;
import com.smartmed.consumption.ConsumptionAllocation;
import com.smartmed.engine.database.service.MongoEventStore;
import com.smartmed.engine.database.service.MongoStockLedger;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.database.service.SequenceService;
import com.smartmed.engine.database.transaction.FailureInjector;
import com.smartmed.engine.database.transaction.InjectedFailureException;
import com.smartmed.engine.database.transaction.TransactionalExecutor;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.InvalidStockEventException;
import com.smartmed.engine.os.events.RegisterResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.events.TransientStockException;
import com.smartmed.medicine.Medicine;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/** Unit tests for the E3 Database Engine core components (no Docker required). */
class DatabaseEngineUnitTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    @Test void failureInjectorArmsFiresAndDisarms() {
        FailureInjector fi = new FailureInjector();
        fi.check(FailureInjector.AFTER_FIRST_BATCH, "e1");
        fi.arm("e1", 2);
        assertThrows(InjectedFailureException.class, () -> fi.check(FailureInjector.AFTER_FIRST_BATCH, "e1"));
        assertThrows(InjectedFailureException.class, () -> fi.check(FailureInjector.AFTER_FIRST_BATCH, "e1"));
        fi.check(FailureInjector.AFTER_FIRST_BATCH, "e1");
        fi.arm("e2", 1);
        fi.disarm("e2");
        fi.check(FailureInjector.AFTER_FIRST_BATCH, "e2");
    }

    @Test void transactionalExecutorRunsDirectlyWhenNoManager() {
        @SuppressWarnings("unchecked")
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        TransactionalExecutor exec = new TransactionalExecutor(provider);
        assertFalse(exec.enabled());
        assertEquals(42, exec.execute(() -> 42));
    }

    @Test void sequenceServiceIncrementsAtomically() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Counter c = new Counter();
        c.id = "po-20260615";
        c.seq = 7;
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(Counter.class)))
                .thenReturn(c);
        SequenceService seq = new SequenceService(mongo);
        assertEquals(7, seq.next("po-20260615"));
    }

    @Test void mongoEventStoreRegistersAndDetectsDuplicates() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoEventStore store = new MongoEventStore(mongo);
        StockEvent ev = StockEvent.builder("ev-1", StockEventType.CONSUMPTION, "m1", 5).department("ICU").build();

        assertTrue(store.register(ev).created());

        StockEventRecord existing = StockEventRecord.from(ev);
        existing.status = EventStatus.COMPLETED;
        when(mongo.insert(any(StockEventRecord.class))).thenThrow(new DuplicateKeyException("dup"));
        when(mongo.findById("ev-1", StockEventRecord.class)).thenReturn(existing);

        RegisterResult res = store.register(ev);
        assertFalse(res.created());
        assertEquals(EventStatus.COMPLETED, res.existing().status());
    }

    @Test void mongoStockLedgerRejectsUnknownMedicineAndMapsDataAccessToTransient() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        TransactionalExecutor tx = new TransactionalExecutor(provider);
        MongoStockLedger ledger = new MongoStockLedger(mongo, tx, new FailureInjector(), CLOCK);

        StockEvent ev = StockEvent.builder("ev-2", StockEventType.CONSUMPTION, "missing", 5).department("ICU").build();
        assertThrows(InvalidStockEventException.class, () -> ledger.apply(ev));

        when(mongo.findById("missing", Medicine.class)).thenThrow(new DataAccessResourceFailureException("db down"));
        assertThrows(TransientStockException.class, () -> ledger.apply(ev));
    }

    @Test void mongoStockLedgerCompensatesBatchesAndMedicineTotalOnNonTxFailure() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<MongoTransactionManager> provider = mock(ObjectProvider.class);
        TransactionalExecutor tx = new TransactionalExecutor(provider);
        FailureInjector fi = new FailureInjector();
        fi.arm("ev-comp", 1);
        MongoStockLedger ledger = new MongoStockLedger(mongo, tx, fi, CLOCK);

        Medicine med = new Medicine();
        med.id = "m1";
        med.name = "Paracetamol";
        med.active = true;

        StockBatch b = new StockBatch();
        b.id = "b1";
        b.medicineId = "m1";
        b.batchNumber = "B1";
        b.quantity = 50;
        b.expiryDate = LocalDate.of(2026, 12, 1);

        when(mongo.findById("m1", Medicine.class)).thenReturn(med);
        when(mongo.findOne(any(Query.class), eq(com.smartmed.consumption.ConsumptionLog.class))).thenReturn(null);
        when(mongo.find(any(Query.class), eq(ConsumptionAllocation.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(StockBatch.class))).thenReturn(List.of(b));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(StockBatch.class)))
                .thenReturn(b);

        AtomicInteger updateCount = new AtomicInteger();
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class))).thenAnswer(inv -> {
            updateCount.incrementAndGet();
            return com.mongodb.client.result.UpdateResult.acknowledged(1, 1L, null);
        });

        StockEvent ev = StockEvent.builder("ev-comp", StockEventType.CONSUMPTION, "m1", 10).department("ICU").build();
        assertThrows(TransientStockException.class, () -> ledger.apply(ev));
        assertTrue(updateCount.get() >= 2, "Compensates both StockBatch and Medicine.totalQuantity");
        verify(mongo).remove(any(Query.class), eq(ConsumptionAllocation.class));
    }

    @Test void pagesContainsEscapesRegexMetacharacters() {
        var doc = Pages.contains("para.*(500)");
        assertEquals("\\Qpara.*(500)\\E", doc.getString("$regex"));
        assertEquals("i", doc.getString("$options"));
    }
}
