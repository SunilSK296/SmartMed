package com.smartmed.engine.web.controller;

import com.smartmed.common.PageResponse;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.purchaseorder.PurchaseOrder;
import com.smartmed.purchaseorder.PurchaseOrderRequest;
import com.smartmed.purchaseorder.PurchaseOrderService;
import com.smartmed.security.Roles;
import jakarta.validation.Valid;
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

@RestController
@RequestMapping("/api/v1/purchase-orders")
public class PurchaseOrderController {

    private final PurchaseOrderService service;

    public PurchaseOrderController(PurchaseOrderService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize(Roles.INVENTORY)
    public ResponseEntity<Dtos.PurchaseOrderDto> create(@Valid @RequestBody PurchaseOrderRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(dto(service.create(r)));
    }

    @GetMapping
    @PreAuthorize(Roles.MANAGERS)
    public PageResponse<PurchaseOrder> list(@RequestParam(required = false) String status,
                                            @RequestParam(required = false) String supplierId,
                                            @PageableDefault(size = 20, sort = "createdAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(service.search(status, supplierId, pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize(Roles.MANAGERS)
    public Dtos.PurchaseOrderDto get(@PathVariable String id) {
        return dto(service.get(id));
    }

    @PostMapping("/{id}/send")
    @PreAuthorize(Roles.INVENTORY)
    public Dtos.PurchaseOrderDto send(@PathVariable String id) {
        return dto(service.send(id));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize(Roles.INVENTORY)
    public Dtos.PurchaseOrderDto cancel(@PathVariable String id) {
        return dto(service.cancel(id));
    }

    private static Dtos.PurchaseOrderDto dto(PurchaseOrderService.Detail d) {
        return new Dtos.PurchaseOrderDto(d.order(), d.items());
    }
}
