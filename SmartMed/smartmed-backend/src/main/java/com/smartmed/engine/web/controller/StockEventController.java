package com.smartmed.engine.web.controller;

import com.smartmed.common.ApiException;
import com.smartmed.common.PageResponse;
import com.smartmed.engine.database.StockEventRecord;
import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.inventory.StockEventService;
import com.smartmed.security.AuthUser;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Role;
import com.smartmed.security.Roles;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Generic access to the concurrency engine: submit CONSUMPTION / RECEIPT / ADJUSTMENT / WRITE_OFF events. */
@RestController
@RequestMapping("/api/v1/stock-events")
public class StockEventController {

    public record StockEventRequest(@NotNull StockEventType type, @NotBlank String medicineId, long quantity,
                                    String department, String batchId, String batchNumber, String supplierId,
                                    LocalDate expiryDate, @Size(max = 200) String reason, @Size(max = 120) String eventId,
                                    Instant occurredAt) { }

    private final StockEventService service;

    public StockEventController(StockEventService service) {
        this.service = service;
    }

    /**
     * Pharmacy Staff may submit CONSUMPTION; Inventory Managers may submit RECEIPT, ADJUSTMENT and WRITE_OFF.
     * {@code wait=false} returns 202 immediately; poll {@code GET /stock-events/{id}}.
     */
    @PostMapping
    @PreAuthorize(Roles.ANY)
    public ResponseEntity<?> submit(@Valid @RequestBody StockEventRequest r,
                                    @RequestParam(defaultValue = "true") boolean wait) {
        AuthUser u = CurrentUser.require();
        boolean allowed = r.type() == StockEventType.CONSUMPTION ? u.role() == Role.PHARMACY_STAFF
                : u.role() == Role.INVENTORY_MANAGER;
        if (!allowed) {
            throw ApiException.forbidden("Role " + u.role() + " may not submit " + r.type() + " events");
        }
        String id = r.eventId() == null || r.eventId().isBlank() ? "evt-" + UUID.randomUUID() : r.eventId().trim();
        StockEvent ev = StockEvent.builder(id, r.type(), r.medicineId(), r.quantity()).department(r.department())
                .batchId(r.batchId()).batchNumber(r.batchNumber()).supplierId(r.supplierId()).expiryDate(r.expiryDate())
                .reason(r.reason()).occurredAt(r.occurredAt()).user(u.id(), u.username()).build();
        StockEventService.Outcome o = service.submit(ev, wait);
        StockEventService.throwIfFailed(o.result());
        if (o.finished()) {
            return ResponseEntity.status(o.submit() == com.smartmed.engine.os.worker.SubmitOutcome.DUPLICATE
                    ? HttpStatus.OK : HttpStatus.CREATED).body(StockEventService.resultOf(service.get(id)));
        }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(new Dtos.EventAccepted(id, String.valueOf(o.status()),
                "Event queued - poll GET /api/v1/stock-events/" + id));
    }

    @GetMapping
    @PreAuthorize(Roles.MANAGERS)
    public PageResponse<StockEventRecord> list(@RequestParam(required = false) String status,
                                               @RequestParam(required = false) String type,
                                               @RequestParam(required = false) String medicineId,
                                               @PageableDefault(size = 20, sort = "submittedAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(service.list(status, type, medicineId, pageable));
    }

    @GetMapping("/{eventId}")
    @PreAuthorize(Roles.ANY)
    public StockEventRecord get(@PathVariable String eventId) {
        StockEventRecord r = service.get(eventId);
        AuthUser u = CurrentUser.require();
        if (u.role() == Role.PHARMACY_STAFF && !u.id().equals(r.userId)) {
            throw ApiException.forbidden("Not your event");
        }
        return r;
    }
}
