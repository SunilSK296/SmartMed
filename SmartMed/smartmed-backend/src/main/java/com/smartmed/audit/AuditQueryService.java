package com.smartmed.audit;

import com.smartmed.engine.database.service.Pages;
import com.smartmed.security.Role;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

/** Read access to the audit trail. Inventory Managers only see stock / restock / procurement records. */
@Service
public class AuditQueryService {

    static final List<String> INVENTORY_CATEGORIES = List.of("STOCK", "RESTOCK", "PROCUREMENT");

    private final MongoTemplate mongo;

    public AuditQueryService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public Page<AuditLog> search(Role role, String category, String action, String username, String medicineId,
                                 Instant from, Instant to, Pageable pageable) {
        Document f = new Document();
        if (role == Role.INVENTORY_MANAGER) {
            if (category != null && !category.isBlank() && !INVENTORY_CATEGORIES.contains(category.toUpperCase())) {
                f.append("category", "__none__");                      // requested a category they may not see
            } else if (category != null && !category.isBlank()) {
                f.append("category", category.toUpperCase());
            } else {
                f.append("category", new Document("$in", INVENTORY_CATEGORIES));
            }
        } else if (category != null && !category.isBlank()) {
            f.append("category", category.toUpperCase());
        }
        if (action != null && !action.isBlank()) {
            f.append("action", Pages.contains(action));
        }
        if (username != null && !username.isBlank()) {
            f.append("username", username);
        }
        if (medicineId != null && !medicineId.isBlank()) {
            f.append("medicineId", medicineId);
        }
        Pages.range(f, "timestamp", from == null ? null : Date.from(from), to == null ? null : Date.from(to));
        return Pages.find(mongo, f, pageable, AuditLog.class);
    }
}
