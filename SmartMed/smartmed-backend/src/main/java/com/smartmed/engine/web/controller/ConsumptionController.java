package com.smartmed.engine.web.controller;

import com.smartmed.common.PageResponse;
import com.smartmed.consumption.ConsumptionLog;
import com.smartmed.consumption.ConsumptionRequest;
import com.smartmed.consumption.ConsumptionService;
import com.smartmed.consumption.ConsumptionUploadResult;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Roles;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/consumption")
public class ConsumptionController {

    private final ConsumptionService service;

    public ConsumptionController(ConsumptionService service) {
        this.service = service;
    }

    /**
     * Records a single consumption. 201 = applied, 200 = duplicate of an already processed event (idempotent replay),
     * 202 = accepted but still being processed, 422 = insufficient stock.
     */
    @PostMapping
    @PreAuthorize(Roles.STAFF)
    public ResponseEntity<Dtos.ConsumptionResponse> record(@Valid @RequestBody ConsumptionRequest r,
                                                           @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        ConsumptionService.Result res = service.record(r, key, CurrentUser.require());
        EventResult er = res.outcome().result();
        if (er == null || !er.isSuccess()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(new Dtos.ConsumptionResponse(res.eventId(),
                    String.valueOf(res.status()), res.duplicate(), null, r.quantity(), 0, null, List.of()));
        }
        Dtos.ConsumptionResponse body = new Dtos.ConsumptionResponse(res.eventId(), er.status().name(), res.duplicate(),
                er.resultingTotal(), er.quantityApplied(), er.latencyMs(), er.workerName(),
                er.allocations().stream().map(a -> a.batchNumber() + " x" + a.quantity()).toList());
        return ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(body);
    }

    /**
     * Bulk uploads consumption records via Excel (.xlsx) or CSV file.
     * Evaluates and records each row through the Concurrency Engine with FEFO batch deduction.
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Roles.STAFF)
    public ResponseEntity<ConsumptionUploadResult> upload(@RequestParam("file") MultipartFile file) {
        ConsumptionUploadResult result = service.uploadSheet(file, CurrentUser.require());
        return ResponseEntity.ok(result);
    }

    /**
     * Downloads a sample CSV/Excel template for bulk consumption uploads.
     */
    @GetMapping(value = "/template", produces = "text/csv")
    @PreAuthorize(Roles.STAFF)
    public ResponseEntity<byte[]> template() {
        byte[] csv = service.generateTemplate();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"consumption_template.csv\"")
                .body(csv);
    }

    @GetMapping
    @PreAuthorize(Roles.ANY)
    public PageResponse<ConsumptionLog> history(@RequestParam(required = false) String medicineId,
                                                @RequestParam(required = false) String department,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                @PageableDefault(size = 20, sort = "consumedAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        Page<ConsumptionLog> p = service.history(CurrentUser.require(), medicineId, department, from, to, pageable);
        return PageResponse.of(p);
    }
}
