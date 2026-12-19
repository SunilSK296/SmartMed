package com.smartmed.engine.database.repository;

import com.smartmed.batch.StockBatch;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface StockBatchRepository extends MongoRepository<StockBatch, String> {
    List<StockBatch> findByMedicineId(String medicineId);
    boolean existsByMedicineId(String medicineId);
    Optional<StockBatch> findByMedicineIdAndBatchNumber(String medicineId, String batchNumber);
}
