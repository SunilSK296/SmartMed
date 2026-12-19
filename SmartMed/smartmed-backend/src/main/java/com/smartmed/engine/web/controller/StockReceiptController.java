package com.smartmed.engine.web.controller;

import com.smartmed.common.PageResponse;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Roles;
import com.smartmed.stockreceipt.StockReceipt;
import com.smartmed.stockreceipt.StockReceiptRequest;
import com.smartmed.stockreceipt.StockReceiptService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/stock-receipts")
public class StockReceiptController {

    private final StockReceiptService service;

    public StockReceiptController(StockReceiptService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize(Roles.INVENTORY)
    public ResponseEntity<List<StockReceipt>> receive(@Valid @RequestBody StockReceiptRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.receive(r, CurrentUser.require()));
    }

    @GetMapping
    @PreAuthorize(Roles.MANAGERS)
    public PageResponse<StockReceipt> list(@RequestParam(required = false) String purchaseOrderId,
                                           @RequestParam(required = false) String medicineId,
                                           @PageableDefault(size = 20, sort = "receivedAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(service.search(purchaseOrderId, medicineId, pageable));
    }
}
