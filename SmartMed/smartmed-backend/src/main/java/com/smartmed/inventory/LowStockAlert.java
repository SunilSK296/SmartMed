package com.smartmed.inventory;

import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("low_stock_alerts")
@CompoundIndex(name = "status_created", def = "{'status': 1, 'createdAt': -1}")
public class LowStockAlert {
    @Id
    public String id;
    @Indexed(unique = true, sparse = true)
    public String openKey;
    @Indexed
    public String medicineId;
    public String medicineName;
    public AlertType type;
    public String status = "OPEN";
    public long currentQuantity;
    public long threshold;
    public String batchId;
    public String batchNumber;
    public LocalDate expiryDate;
    public Long daysToExpiry;
    public String message;
    public Instant createdAt;
    public Instant resolvedAt;
}
