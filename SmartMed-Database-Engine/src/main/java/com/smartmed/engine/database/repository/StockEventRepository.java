package com.smartmed.engine.database.repository;

import com.smartmed.engine.database.StockEventRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface StockEventRepository extends MongoRepository<StockEventRecord, String> {
}
