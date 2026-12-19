package com.smartmed.engine.database.repository;

import com.smartmed.consumption.ConsumptionAllocation;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ConsumptionAllocationRepository extends MongoRepository<ConsumptionAllocation, String> {
    List<ConsumptionAllocation> findByEventId(String eventId);
    void deleteByEventId(String eventId);
}
