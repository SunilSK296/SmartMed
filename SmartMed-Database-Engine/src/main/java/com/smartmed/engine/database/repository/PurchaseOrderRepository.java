package com.smartmed.engine.database.repository;

import com.smartmed.purchaseorder.PoStatus;
import com.smartmed.purchaseorder.PurchaseOrder;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface PurchaseOrderRepository extends MongoRepository<PurchaseOrder, String> {
    long countByStatus(PoStatus status);
}
