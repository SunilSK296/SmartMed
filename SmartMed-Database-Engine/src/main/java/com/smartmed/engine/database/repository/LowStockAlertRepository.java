package com.smartmed.engine.database.repository;

import com.smartmed.inventory.LowStockAlert;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface LowStockAlertRepository extends MongoRepository<LowStockAlert, String> {
    Optional<LowStockAlert> findByOpenKey(String openKey);
    List<LowStockAlert> findByMedicineIdAndStatus(String medicineId, String status);
    Page<LowStockAlert> findByStatus(String status, Pageable pageable);
    long countByStatus(String status);
}
