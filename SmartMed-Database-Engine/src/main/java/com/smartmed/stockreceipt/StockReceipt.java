package com.smartmed.stockreceipt;

import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Collection 12 - STOCK_RECEIPTS. {@code eventId} is unique: a receipt is recorded at most once. */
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
