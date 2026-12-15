package com.smartmed.inventory;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartmed.batch.StockBatch;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.medicine.Medicine;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class PriorityInputsFactoryTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    private static StockBatch batch(long qty, int days) {
        StockBatch b = new StockBatch();
        b.quantity = qty;
        b.expiryDate = TODAY.plusDays(days);
        return b;
    }

    @Test void separatesUsableExpiringSoonAndExpiredStock() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.find(any(Query.class), eq(StockBatch.class))).thenReturn(List.of(
                batch(100, 10), batch(50, 30), batch(200, 31), batch(70, -2)));
        PriorityInputsFactory f = new PriorityInputsFactory(mongo,
                Clock.fixed(TODAY.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        Medicine m = new Medicine();
        m.id = "m";
        m.reorderLevel = 300;
        m.criticality = Criticality.HIGH;
        m.avgDailyConsumption = 12.5;
        PriorityInputsFactory.StockPosition p = f.position(m);
        assertEquals(350, p.usable());
        assertEquals(150, p.expiringSoon(), "batches expiring within 30 days (10 and 30 days)");
        assertEquals(70, p.expired());
        assertEquals(200, p.effective());
        assertEquals(350, p.inputs().currentStock());
        assertEquals(3, p.inputs().batches().size(), "expired stock is not usable and is excluded from the expiry-risk input");
        assertEquals(12.5, p.inputs().avgDailyConsumption());
        assertEquals(Criticality.HIGH, p.inputs().criticality());
    }
}
