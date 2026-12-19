package com.smartmed.engine.web.notification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("notifications")
@CompoundIndex(name = "status_next", def = "{'status': 1, 'nextAttemptAt': 1}")
public class NotificationDoc {
    @Id
    public String id;
    public String type;
    public String severity;
    public String title;
    public String message;
    public List<String> audience = new ArrayList<>();
    public Map<String, Object> data;
    public String status = "PENDING";
    public int attempts;
    public Instant nextAttemptAt;
    public String lastError;
    public Instant createdAt;
    public Instant deliveredAt;
    public List<String> readBy = new ArrayList<>();
}
