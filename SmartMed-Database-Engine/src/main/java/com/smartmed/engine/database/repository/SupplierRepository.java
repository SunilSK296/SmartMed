package com.smartmed.engine.database.repository;

import com.smartmed.supplier.Supplier;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface SupplierRepository extends MongoRepository<Supplier, String> {
    boolean existsByNameIgnoreCase(String name);
}
