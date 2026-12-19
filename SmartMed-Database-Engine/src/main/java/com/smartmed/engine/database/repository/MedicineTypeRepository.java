package com.smartmed.engine.database.repository;

import com.smartmed.medicine.MedicineType;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface MedicineTypeRepository extends MongoRepository<MedicineType, String> {
    Optional<MedicineType> findByNameIgnoreCase(String name);
}
