package com.smartmed.inventory;

import com.smartmed.batch.StockBatch;
import com.smartmed.engine.daa.priority.BatchExpiry;
import com.smartmed.engine.daa.priority.PriorityCalculator;
import com.smartmed.engine.daa.priority.PriorityInputs;
import com.smartmed.medicine.Medicine;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

@Component
public class PriorityInputsFactory {
    public record StockPosition(long usable, long expiringSoon, long expired, long effective, PriorityInputs inputs,
                                List<StockBatch> batches) { }

    private final MongoTemplate mongo;
    private final Clock clock;

    public PriorityInputsFactory(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    public StockPosition position(Medicine m) {
        LocalDate today = LocalDate.now(clock);
        List<StockBatch> batches = mongo.find(Query.query(Criteria.where("medicineId").is(m.id).and("quantity").gt(0)),
                StockBatch.class);
        long usable = 0;
        long soon = 0;
        long expired = 0;
        List<BatchExpiry> be = new ArrayList<>();
        for (StockBatch b : batches) {
            long days = ChronoUnit.DAYS.between(today, b.expiryDate);
            if (days < 0) {
                expired += b.quantity;
                continue;
            }
            usable += b.quantity;
            if (days <= PriorityCalculator.EXPIRY_WINDOW_DAYS) {
                soon += b.quantity;
            }
            be.add(new BatchExpiry(b.quantity, days));
        }
        PriorityInputs in = new PriorityInputs(usable, m.reorderLevel, m.avgDailyConsumption, m.criticality, be);
        return new StockPosition(usable, soon, expired, usable - soon, in, batches);
    }
}
