package com.smartmed.audit;

import java.time.Instant;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("audit_log")
@CompoundIndexes({
        @CompoundIndex(name = "category_time", def = "{'category': 1, 'timestamp': -1}"),
        @CompoundIndex(name = "medicine_time", def = "{'medicineId': 1, 'timestamp': -1}")
})
public class AuditLog {
    @Id
    public String id;
    @Indexed
    public Instant timestamp;
    public String userId;
    public String username;
    public String role;
    public String category;
    public String action;
    public String entityType;
    public String entityId;
    public String medicineId;
    public String medicineName;
    public Map<String, Object> details;
}
