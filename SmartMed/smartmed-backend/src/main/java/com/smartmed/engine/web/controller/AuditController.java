package com.smartmed.engine.web.controller;

import com.smartmed.audit.AuditLog;
import com.smartmed.audit.AuditQueryService;
import com.smartmed.common.PageResponse;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Roles;
import java.time.Instant;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-logs")
public class AuditController {

    private final AuditQueryService audits;

    public AuditController(AuditQueryService audits) {
        this.audits = audits;
    }

    /** Inventory Managers see stock / restock / procurement records; the Pharmacy Manager sees everything. */
    @GetMapping
    @PreAuthorize(Roles.MANAGERS)
    public PageResponse<AuditLog> list(@RequestParam(required = false) String category,
                                       @RequestParam(required = false) String action,
                                       @RequestParam(required = false) String username,
                                       @RequestParam(required = false) String medicineId,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                       @PageableDefault(size = 25, sort = "timestamp", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(audits.search(CurrentUser.require().role(), category, action, username, medicineId, from,
                to, pageable));
    }
}
