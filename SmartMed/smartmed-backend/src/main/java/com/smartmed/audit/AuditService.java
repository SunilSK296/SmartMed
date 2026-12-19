package com.smartmed.audit;

import com.smartmed.security.AuthUser;
import com.smartmed.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

/** Append-only audit trail (NFR-17: user, timestamp, action, medicine for every stock-changing operation). */
@Service
public class AuditService {

    private static final Logger LOG = LoggerFactory.getLogger(AuditService.class);

    private final MongoTemplate mongo;
    private final Clock clock;

    public AuditService(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    /** Audit entry attributed to the current user (or the system for scheduled work). */
    public void log(String category, String action, String entityType, String entityId, String medicineId,
                    String medicineName, Map<String, Object> details) {
        write(CurrentUser.orSystem(), category, action, entityType, entityId, medicineId, medicineName, details);
    }

    /** Audit entry attributed to an explicit user (used by the engine, which runs outside the request thread). */
    public void logAs(String userId, String username, String category, String action, String entityType, String entityId,
                      String medicineId, String medicineName, Map<String, Object> details) {
        AuditLog a = new AuditLog();
        a.timestamp = Instant.now(clock);
        a.userId = userId == null ? "system" : userId;
        a.username = username == null ? "system" : username;
        a.role = "-";
        fill(a, category, action, entityType, entityId, medicineId, medicineName, details);
    }

    private void write(AuthUser u, String category, String action, String entityType, String entityId,
                       String medicineId, String medicineName, Map<String, Object> details) {
        AuditLog a = new AuditLog();
        a.timestamp = Instant.now(clock);
        a.userId = u.id();
        a.username = u.username();
        a.role = u.role().name();
        fill(a, category, action, entityType, entityId, medicineId, medicineName, details);
    }

    private void fill(AuditLog a, String category, String action, String entityType, String entityId,
                      String medicineId, String medicineName, Map<String, Object> details) {
        a.category = category;
        a.action = action;
        a.entityType = entityType;
        a.entityId = entityId;
        a.medicineId = medicineId;
        a.medicineName = medicineName;
        a.details = details;
        try {
            mongo.insert(a);
        } catch (RuntimeException e) {
            // an audit failure must never break the business operation; it is surfaced in the log
            LOG.error("AUDIT WRITE FAILED action={} entity={}:{} - {}", action, entityType, entityId, e.getMessage());
        }
    }
}
