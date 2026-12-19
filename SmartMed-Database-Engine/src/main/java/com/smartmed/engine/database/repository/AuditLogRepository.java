package com.smartmed.engine.database.repository;

import com.smartmed.audit.AuditLog;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AuditLogRepository extends MongoRepository<AuditLog, String> {
}
