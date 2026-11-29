package com.smartmed.engine.web.controller;

import com.smartmed.batch.BatchRequests;
import com.smartmed.batch.BatchService;
import com.smartmed.batch.StockBatch;
import com.smartmed.common.PageResponse;
import com.smartmed.engine.web.dto.DtoMapper;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.security.Roles;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/batches")
public class BatchController {

    private final BatchService service;
    private final DtoMapper mapper;

    public BatchController(BatchService service, DtoMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize(Roles.ANY)
    public PageResponse<Dtos.BatchDto> list(@RequestParam(required = false) String medicineId,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) Integer expiringWithinDays,
                                            @RequestParam(required = false) String supplierId,
                                            @PageableDefault(size = 20, sort = "expiryDate") Pageable pageable) {
        Page<StockBatch> p = service.search(medicineId, status, expiringWithinDays, supplierId, pageable);
        return new PageResponse<>(mapper.batches(p.getContent()), p.getNumber(), p.getSize(), p.getTotalElements(),
                p.getTotalPages());
    }

    @GetMapping("/{id}")
    @PreAuthorize(Roles.ANY)
    public Dtos.BatchDto get(@PathVariable String id) {
        return mapper.batch(service.get(id));
    }

    @PostMapping
    @PreAuthorize(Roles.INVENTORY)
    public ResponseEntity<Dtos.BatchDto> create(@Valid @RequestBody BatchRequests.Create r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.batch(service.create(r)));
    }

    @PutMapping("/{id}")
    @PreAuthorize(Roles.INVENTORY)
    public Dtos.BatchDto update(@PathVariable String id, @Valid @RequestBody BatchRequests.Update r) {
        return mapper.batch(service.update(id, r));
    }
}
