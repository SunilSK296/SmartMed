package com.smartmed.consumption;

import com.smartmed.common.ApiException;
import com.smartmed.config.AppProperties;
import com.smartmed.engine.database.repository.MedicineRepository;
import com.smartmed.engine.database.service.Pages;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.os.worker.SubmitOutcome;
import com.smartmed.inventory.StockEventService;
import com.smartmed.medicine.Medicine;
import com.smartmed.security.AuthUser;
import com.smartmed.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

@Service
public class ConsumptionService {

    /** @param duplicate true if the idempotency key had already been used */
    public record Result(String eventId, EventStatus status, boolean duplicate, StockEventService.Outcome outcome) { }

    private final StockEventService events;
    private final MedicineRepository medicines;
    private final MongoTemplate mongo;
    private final AppProperties props;
    private final Clock clock;

    public ConsumptionService(StockEventService events, MedicineRepository medicines, MongoTemplate mongo,
                              AppProperties props, Clock clock) {
        this.events = events;
        this.medicines = medicines;
        this.mongo = mongo;
        this.props = props;
        this.clock = clock;
    }

    /**
     * Records a consumption through the concurrency engine. {@code idempotencyKey} (header or body eventId)
     * makes client retries safe: the same key is never applied twice.
     */
    public Result record(ConsumptionRequest r, String idempotencyKey, AuthUser user) {
        Medicine m = medicines.findById(r.medicineId()).orElseThrow(() -> ApiException.notFound("Medicine", r.medicineId()));
        if (!m.active) {
            throw ApiException.unprocessable("MEDICINE_INACTIVE", "Medicine is inactive: " + m.name);
        }
        if (props.departments().stream().noneMatch(d -> d.equalsIgnoreCase(r.department().trim()))) {
            throw ApiException.badRequest("Unknown department '" + r.department() + "'. Allowed: " + props.departments());
        }
        Instant now = Instant.now(clock);
        if (r.consumedAt() != null && r.consumedAt().isAfter(now.plusSeconds(60))) {
            throw ApiException.badRequest("consumedAt must not be in the future");
        }
        String key = firstNonBlank(idempotencyKey, r.eventId());
        String eventId = key != null ? key : "consume-" + UUID.randomUUID();
        StockEvent ev = StockEvent.builder(eventId, StockEventType.CONSUMPTION, m.id, r.quantity())
                .department(canonical(r.department())).user(user.id(), user.username())
                .occurredAt(r.consumedAt() == null ? now : r.consumedAt()).build();
        StockEventService.Outcome o = events.submit(ev, true);
        boolean dup = o.submit() == SubmitOutcome.DUPLICATE;
        StockEventService.throwIfFailed(o.result());
        return new Result(eventId, o.status(), dup, o);
    }

    private String canonical(String dep) {
        return props.departments().stream().filter(d -> d.equalsIgnoreCase(dep.trim())).findFirst().orElse(dep.trim());
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        return b != null && !b.isBlank() ? b.trim() : null;
    }

    /** History. Pharmacy Staff only see their own entries (role-based data access, NFR-18). */
    public Page<ConsumptionLog> history(AuthUser viewer, String medicineId, String department, Instant from, Instant to,
                                        Pageable pageable) {
        Document f = new Document();
        if (viewer.role() == Role.PHARMACY_STAFF) {
            f.append("userId", viewer.id());
        }
        if (medicineId != null && !medicineId.isBlank()) {
            f.append("medicineId", medicineId);
        }
        if (department != null && !department.isBlank()) {
            f.append("department", department);
        }
        Pages.range(f, "consumedAt", from == null ? null : Date.from(from), to == null ? null : Date.from(to));
        return Pages.find(mongo, f, pageable, ConsumptionLog.class);
    }
}
