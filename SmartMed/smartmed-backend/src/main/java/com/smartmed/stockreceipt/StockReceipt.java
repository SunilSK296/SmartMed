package com.smartmed.stockreceipt;

import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("stock_receipts")
public class StockReceipt {
    @Id
    public String id;
    @Indexed(unique = true)
    public String eventId;
    @Indexed
    public String receiptNumber;
    @Indexed
    public String purchaseOrderId;
    public String poNumber;
    public String supplierId;
    public String medicineId;
    public String medicineName;
    public String batchNumber;
    public long quantity;
    public LocalDate expiryDate;
    public String receivedBy;
    public Instant receivedAt;
}
