package com.smartmed.engine.web.controller;

import com.smartmed.common.PageResponse;
import com.smartmed.security.Roles;
import com.smartmed.supplier.Supplier;
import com.smartmed.supplier.SupplierRequest;
import com.smartmed.supplier.SupplierService;
import jakarta.validation.Valid;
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
@RequestMapping("/api/v1/suppliers")
public class SupplierController {

    private final SupplierService service;

    public SupplierController(SupplierService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(Roles.MANAGERS)
    public PageResponse<Supplier> list(@RequestParam(required = false) String q,
                                       @RequestParam(required = false) Boolean active,
                                       @PageableDefault(size = 20, sort = "name") Pageable pageable) {
        return PageResponse.of(service.search(q, active, pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize(Roles.MANAGERS)
    public Supplier get(@PathVariable String id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize(Roles.INVENTORY)
    public ResponseEntity<Supplier> create(@Valid @RequestBody SupplierRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(r));
    }

    @PutMapping("/{id}")
    @PreAuthorize(Roles.INVENTORY)
    public Supplier update(@PathVariable String id, @Valid @RequestBody SupplierRequest r) {
        return service.update(id, r);
    }
}
