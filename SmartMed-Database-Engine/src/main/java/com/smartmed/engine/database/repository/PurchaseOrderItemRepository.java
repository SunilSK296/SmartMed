package com.smartmed.engine.database.repository;

import com.smartmed.purchaseorder.PurchaseOrderItem;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface PurchaseOrderItemRepository extends MongoRepository<PurchaseOrderItem, String> {
    List<PurchaseOrderItem> findByPurchaseOrderId(String purchaseOrderId);
    boolean existsByMedicineId(String medicineId);
}
