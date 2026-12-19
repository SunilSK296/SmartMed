package com.smartmed.batch;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Collection 4 - STOCK_BATCHES. {@code appliedEventIds} holds the most recent event ids applied to this
 * batch: a quantity update carries {@code appliedEventIds != eventId} in its filter, which makes every
 * single-batch update idempotent (basis of crash recovery without multi-document transactions).
 */
@Document("stock_batches")
@CompoundIndexes({
        @CompoundIndex(name = "uq_medicine_batchno", def = "{'medicineId': 1, 'batchNumber': 1}", unique = true),
        @CompoundIndex(name = "fefo", def = "{'medicineId': 1, 'expiryDate': 1, 'receivedDate': 1}"),
        @CompoundIndex(name = "expiry_scan", def = "{'expiryDate': 1, 'quantity': 1}")
})
public class StockBatch {
    @Id
    public String id;
    public String medicineId;
    public String batchNumber;
    public String supplierId;
    public long quantity;
    public long initialQuantity;
    public long writtenOffQuantity;
    public LocalDate expiryDate;
    public LocalDate receivedDate;
    public boolean demo;
    @Indexed
    public List<String> appliedEventIds = new ArrayList<>();
    public Instant createdAt;
    public Instant updatedAt;
    @Version
    public Long version;

    /** ACTIVE, DEPLETED or EXPIRED - derived, so it can never get out of sync with quantity/expiry. */
    public String statusOn(LocalDate today) {
        if (quantity > 0 && expiryDate != null && expiryDate.isBefore(today)) {
            return "EXPIRED";
        }
        return quantity <= 0 ? "DEPLETED" : "ACTIVE";
    }
}
