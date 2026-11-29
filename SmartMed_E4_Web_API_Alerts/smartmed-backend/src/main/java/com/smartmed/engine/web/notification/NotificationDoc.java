package com.smartmed.engine.web.notification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/** Technical collection NOTIFICATIONS: an outbox - persisted first, delivered (and retried) afterwards. */
@Document("notifications")
@CompoundIndex(name = "status_next", def = "{'status': 1, 'nextAttemptAt': 1}")
public class NotificationDoc {
    @Id
    public String id;
    /** CRITICAL_STOCK, EXPIRY, RESTOCK_URGENT, RESTOCK_DECISION, PROCUREMENT, SYSTEM */
    public String type;
    /** INFO, WARNING, CRITICAL */
    public String severity;
    public String title;
    public String message;
    public List<String> audience = new ArrayList<>();
    public Map<String, Object> data;
    /** PENDING, DELIVERED, FAILED */
    public String status = "PENDING";
    public int attempts;
    public Instant nextAttemptAt;
    public String lastError;
    public Instant createdAt;
    public Instant deliveredAt;
    public List<String> readBy = new ArrayList<>();
}
