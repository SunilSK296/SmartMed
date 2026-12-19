package com.smartmed.engine.database.repository;

import com.smartmed.medicine.Medicine;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface MedicineRepository extends MongoRepository<Medicine, String> {
    Optional<Medicine> findByCode(String code);
    boolean existsByCode(String code);
    boolean existsByTypeId(String typeId);
    List<Medicine> findByActiveTrue();
}
