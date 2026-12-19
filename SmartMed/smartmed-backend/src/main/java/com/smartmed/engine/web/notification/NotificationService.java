package com.smartmed.engine.web.notification;

import com.smartmed.config.AppProperties;
import com.smartmed.security.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Outbox-style notification service (FR-20, NFR-12): a notification is persisted first, then delivered through
 * every channel; failed deliveries are retried by a scheduled dispatcher with a bounded number of attempts.
 */
@Service
public class NotificationService {

    private static final Logger LOG = LoggerFactory.getLogger(NotificationService.class);

    private final MongoTemplate mongo;
    private final List<NotificationChannel> channels;
    private final AppProperties.Notifications cfg;
    private final Clock clock;

    public NotificationService(MongoTemplate mongo, List<NotificationChannel> channels, AppProperties props, Clock clock) {
        this.mongo = mongo;
        this.channels = channels;
        this.cfg = props.notifications();
        this.clock = clock;
    }

    public NotificationDoc publish(String type, String severity, String title, String message, List<Role> audience,
                                   Map<String, Object> data) {
        NotificationDoc n = new NotificationDoc();
        n.type = type;
        n.severity = severity;
        n.title = title;
        n.message = message;
        n.audience = audience.stream().map(Role::name).toList();
        n.data = data;
        n.createdAt = Instant.now(clock);
        n.nextAttemptAt = n.createdAt;
        mongo.insert(n);
        attempt(n);                       // first delivery attempt right away; retries are scheduled
        return n;
    }

    /** Convenience: notify both managers. */
    public NotificationDoc publishToManagers(String type, String severity, String title, String message,
                                             Map<String, Object> data) {
        return publish(type, severity, title, message, List.of(Role.INVENTORY_MANAGER, Role.PHARMACY_MANAGER), data);
    }

    @Scheduled(fixedDelayString = "${smartmed.notifications.dispatch-interval-ms:2000}")
    public void dispatchPending() {
        Query q = Query.query(Criteria.where("status").is("PENDING").and("nextAttemptAt").lte(Instant.now(clock)))
                .with(Sort.by("nextAttemptAt")).limit(50);
        for (NotificationDoc n : mongo.find(q, NotificationDoc.class)) {
            attempt(n);
        }
    }

    private void attempt(NotificationDoc n) {
        try {
            for (NotificationChannel c : channels) {
                c.deliver(n);
            }
            mongo.updateFirst(Query.query(Criteria.where("_id").is(n.id)),
                    new Update().set("status", "DELIVERED").set("deliveredAt", Instant.now(clock))
                            .set("attempts", n.attempts + 1).unset("lastError"), NotificationDoc.class);
        } catch (Exception ex) {
            int attempts = n.attempts + 1;
            boolean giveUp = attempts >= cfg.maxAttempts();
            n.attempts = attempts;
            LOG.warn("Notification {} delivery attempt {} failed: {}", n.id, attempts, ex.getMessage());
            mongo.updateFirst(Query.query(Criteria.where("_id").is(n.id)),
                    new Update().set("status", giveUp ? "FAILED" : "PENDING").set("attempts", attempts)
                            .set("lastError", String.valueOf(ex.getMessage()))
                            .set("nextAttemptAt", Instant.now(clock).plus(Duration.ofMillis(cfg.retryDelayMs() * attempts))),
                    NotificationDoc.class);
        }
    }

    // ------------------------------------------------------------------ reading (role-filtered)

    public List<NotificationDoc> listFor(Role role, int limit) {
        Query q = Query.query(Criteria.where("audience").is(role.name())).with(Sort.by(Sort.Direction.DESC, "createdAt"))
                .limit(limit);
        return mongo.find(q, NotificationDoc.class);
    }

    public long unreadCount(Role role, String userId) {
        return mongo.count(Query.query(Criteria.where("audience").is(role.name()).and("readBy").ne(userId)),
                NotificationDoc.class);
    }

    public void markRead(String id, String userId) {
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), new Update().addToSet("readBy", userId),
                NotificationDoc.class);
    }

    public void markAllRead(Role role, String userId) {
        mongo.updateMulti(Query.query(Criteria.where("audience").is(role.name()).and("readBy").ne(userId)),
                new Update().addToSet("readBy", userId), NotificationDoc.class);
    }

    public NotificationDoc get(String id) {
        return mongo.findById(id, NotificationDoc.class);
    }
}
