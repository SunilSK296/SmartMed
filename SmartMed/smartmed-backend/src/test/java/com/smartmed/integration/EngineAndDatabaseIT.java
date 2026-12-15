package com.smartmed.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartmed.batch.StockBatch;
import com.smartmed.consumption.ConsumptionAllocation;
import com.smartmed.engine.database.transaction.FailureInjector;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.medicine.Medicine;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

/**
 * Real MongoDB (replica set, transactions on): concurrency engine + persistent ledger.
 * NFR-02/03/04/16: 100+ simultaneous events, no lost/duplicated updates, no negative stock, no partial transactions.
 */
class EngineAndDatabaseIT extends AbstractIntegrationTest {

    @Autowired StockEngine engine;
    @Autowired MongoTemplate mongo;
    @Autowired FailureInjector injector;

    private Medicine freshMedicine(String code, long... batchQuantities) {
        Medicine m = new Medicine();
        m.code = code;
        m.name = code;
        m.reorderLevel = 10;
        m.criticalLevel = 5;
        m = mongo.insert(m);
        long total = 0;
        int n = 0;
        for (long q : batchQuantities) {
            StockBatch b = new StockBatch();
            b.medicineId = m.id;
            b.batchNumber = code + "-" + n;
            b.quantity = q;
            b.initialQuantity = q;
            b.expiryDate = LocalDate.now().plusDays(30L + 60L * n++);
            b.receivedDate = LocalDate.now();
            mongo.insert(b);
            total += q;
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(m.id)),
                new org.springframework.data.mongodb.core.query.Update().set("totalQuantity", total), Medicine.class);
        return mongo.findById(m.id, Medicine.class);
    }

    private static StockEvent consume(String id, String med, long qty) {
        return StockEvent.builder(id, StockEventType.CONSUMPTION, med, qty).department("ICU").user("it", "it").build();
    }

    @Test void paracetamolDemoThirtyFortyFiftyNeverExceedsOneHundred() throws Exception {
        Medicine m = freshMedicine("IT-PCM", 100);
        List<CompletableFuture<EventResult>> fs = List.of(
                engine.submit(consume("it-a", m.id, 30)).future(), engine.submit(consume("it-b", m.id, 40)).future(),
                engine.submit(consume("it-c", m.id, 50)).future());
        long applied = 0;
        for (var f : fs) {
            EventResult r = f.get(15, TimeUnit.SECONDS);
            if (r.isSuccess()) applied += r.quantityApplied();
        }
        assertTrue(applied <= 100);
        Medicine after = mongo.findById(m.id, Medicine.class);
        assertEquals(100 - applied, after.totalQuantity);
        assertEquals(100 - applied, mongo.find(Query.query(Criteria.where("medicineId").is(m.id)), StockBatch.class).get(0).quantity);
    }

    @Test void hundredsOfSimultaneousEventsConserveStockExactly() throws Exception {
        Medicine m = freshMedicine("IT-HOT", 2000, 2000);
        int n = 300;
        List<CompletableFuture<EventResult>> fs = new ArrayList<>();
        for (int i = 0; i < n; i++) fs.add(engine.submit(consume("it-hot-" + i, m.id, 5)).future());
        long applied = 0;
        for (var f : fs) {
            EventResult r = f.get(60, TimeUnit.SECONDS);
            assertTrue(r.isSuccess(), r.errorMessage());
            applied += r.quantityApplied();
        }
        assertEquals(n * 5L, applied);
        assertEquals(4000 - applied, mongo.findById(m.id, Medicine.class).totalQuantity);
        long batchSum = mongo.find(Query.query(Criteria.where("medicineId").is(m.id)), StockBatch.class).stream().mapToLong(b -> b.quantity).sum();
        assertEquals(4000 - applied, batchSum, "denormalised total equals the sum of batches");
        assertTrue(mongo.find(Query.query(Criteria.where("medicineId").is(m.id)), StockBatch.class).stream().allMatch(b -> b.quantity >= 0));
    }

    @Test void duplicateEventIdIsAppliedOnce() throws Exception {
        Medicine m = freshMedicine("IT-DUP", 100);
        var first = engine.submit(consume("it-dup-1", m.id, 10));
        first.future().get(10, TimeUnit.SECONDS);
        var second = engine.submit(consume("it-dup-1", m.id, 10));
        assertEquals(com.smartmed.engine.os.worker.SubmitOutcome.DUPLICATE, second.outcome());
        assertEquals(90, mongo.findById(m.id, Medicine.class).totalQuantity);
    }

    @Test void fefoConsumesEarliestExpiryFirstAndWritesAllocationRecords() throws Exception {
        Medicine m = freshMedicine("IT-FEFO", 30, 50);       // first batch expires sooner
        EventResult r = engine.submit(consume("it-fefo", m.id, 45)).future().get(10, TimeUnit.SECONDS);
        assertEquals(2, r.allocations().size());
        assertEquals(30, r.allocations().get(0).quantity());
        assertEquals(15, r.allocations().get(1).quantity());
        assertEquals(2, mongo.count(Query.query(Criteria.where("eventId").is("it-fefo")), ConsumptionAllocation.class));
    }

    @Test void injectedFailureAfterFirstBatchRollsEverythingBack() throws Exception {
        Medicine m = freshMedicine("IT-RB", 30, 50);
        injector.arm("it-rb", 10);
        EventResult r = engine.submit(consume("it-rb", m.id, 45)).future().get(20, TimeUnit.SECONDS);
        injector.disarm("it-rb");
        assertFalse(r.isSuccess());
        assertEquals(80, mongo.findById(m.id, Medicine.class).totalQuantity, "no partial transaction (NFR-16)");
        List<StockBatch> bs = mongo.find(Query.query(Criteria.where("medicineId").is(m.id)), StockBatch.class);
        assertEquals(80, bs.stream().mapToLong(b -> b.quantity).sum());
        assertEquals(0, mongo.count(Query.query(Criteria.where("eventId").is("it-rb")), ConsumptionAllocation.class));
    }

    @Test void everyStockEventIsAudited() throws Exception {
        Medicine m = freshMedicine("IT-AUD", 100);
        engine.submit(consume("it-aud-1", m.id, 7)).future().get(10, TimeUnit.SECONDS);
        JsonNode logs = get("/api/v1/audit-logs?medicineId=" + m.id, manager()).json().get("content");
        assertTrue(eventually(5000, () -> get("/api/v1/audit-logs?medicineId=" + m.id, manager()).json().get("totalElements").asInt() > 0));
        JsonNode row = get("/api/v1/audit-logs?medicineId=" + m.id, manager()).json().get("content").get(0);
        assertEquals("STOCK_CONSUMPTION", row.get("action").asText());
        assertEquals("it", row.get("username").asText());
        assertNotNull(row.get("timestamp"));
        assertNotNull(logs);
    }

    @Test void optimisticLockingRejectsAStaleBatchUpdate() {
        String inv = inventory();
        String med = medicineId("AML", inv);
        JsonNode batch = get("/api/v1/batches?medicineId=" + med, inv).json().get("content").get(0);
        String id = batch.get("id").asText();
        long version = batch.get("version").asLong();
        Api first = call("PUT", "/api/v1/batches/" + id, inv, Map.of("supplierId", batch.get("supplierId").asText(), "version", version));
        assertTrue(first.status() == 200 || first.status() == 409);
        Api stale = call("PUT", "/api/v1/batches/" + id, inv, Map.of("batchNumber", batch.get("batchNumber").asText() + "-X", "version", version - 1));
        assertEquals(409, stale.status());
    }

    @Test void uniqueIndexesPreventDuplicatesAtTheDatabaseLevel() {
        Medicine m = freshMedicine("IT-UQ", 10);
        StockBatch dup = new StockBatch();
        dup.medicineId = m.id;
        dup.batchNumber = "IT-UQ-0";
        dup.quantity = 1;
        dup.expiryDate = LocalDate.now().plusDays(10);
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> mongo.insert(dup));
    }
}
