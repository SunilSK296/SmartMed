package com.smartmed.engine.database.repository;

import com.smartmed.consumption.ConsumptionLog;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ConsumptionLogRepository extends MongoRepository<ConsumptionLog, String> {
    Optional<ConsumptionLog> findByEventId(String eventId);
    boolean existsByMedicineId(String medicineId);
}
