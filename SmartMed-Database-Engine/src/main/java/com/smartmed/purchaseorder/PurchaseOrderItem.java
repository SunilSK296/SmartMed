package com.smartmed.purchaseorder;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Collection 11 - PURCHASE_ORDER_ITEMS. */
@Document("purchase_order_items")
@CompoundIndex(name = "uq_po_medicine", def = "{'purchaseOrderId': 1, 'medicineId': 1}", unique = true)
public class PurchaseOrderItem {
    @Id
    public String id;
    @Indexed
    public String purchaseOrderId;
    public String medicineId;
    public String medicineName;
    public long quantityOrdered;
    public long quantityReceived;
    public double unitCost;
    @Version
    public Long version;
}
