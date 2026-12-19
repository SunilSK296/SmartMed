package com.smartmed.engine.database.repository;

import com.smartmed.stockreceipt.StockReceipt;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface StockReceiptRepository extends MongoRepository<StockReceipt, String> {
    Optional<StockReceipt> findByEventId(String eventId);
    List<StockReceipt> findByPurchaseOrderId(String purchaseOrderId);
}
