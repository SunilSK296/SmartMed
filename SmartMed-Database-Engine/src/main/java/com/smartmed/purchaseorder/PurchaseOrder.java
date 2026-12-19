package com.smartmed.purchaseorder;

import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Collection 10 - PURCHASE_ORDERS (line items live in PURCHASE_ORDER_ITEMS). */
@Document("purchase_orders")
@CompoundIndex(name = "status_created", def = "{'status': 1, 'createdAt': -1}")
public class PurchaseOrder {
    @Id
    public String id;
    @Indexed(unique = true)
    public String poNumber;
    @Indexed
    public String supplierId;
    public String supplierName;
    public PoStatus status = PoStatus.CREATED;
    public String taskId;
    public String createdBy;
    public Instant createdAt;
    public Instant updatedAt;
    public LocalDate expectedDate;
    public String notes;
    public int itemCount;
    public long totalQuantity;
    public long receivedQuantity;
    @Version
    public Long version;
}
