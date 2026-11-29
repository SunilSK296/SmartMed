package com.smartmed.engine.web.controller;

import com.smartmed.common.PageResponse;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.restock.ReorderTask;
import com.smartmed.restock.RestockService;
import com.smartmed.restock.TaskStatus;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Roles;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Page;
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

/** Restock requests. View: both managers. Approve/reject: Inventory Manager. Emergency: Pharmacy Manager. */
@RestController
@RequestMapping("/api/v1/restock/tasks")
public class RestockController {

    private final RestockService service;

    public RestockController(RestockService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(Roles.MANAGERS)
    public PageResponse<ReorderTask> list(@RequestParam(required = false) TaskStatus status,
                                          @PageableDefault(size = 20, sort = "priorityScore", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        Page<ReorderTask> p = service.list(status, pageable);
        return PageResponse.of(p);
    }

    /** OPEN tasks in heap order (highest priority first) - the real output of the Indexed Max-Heap. */
    @GetMapping("/priority")
    @PreAuthorize(Roles.MANAGERS)
    public List<Dtos.TaskView> priority() {
        List<Dtos.TaskView> out = new ArrayList<>();
        int rank = 1;
        for (ReorderTask t : service.priorityQueue()) {
            out.add(new Dtos.TaskView(rank++, t));
        }
        return out;
    }

    @GetMapping("/{id}")
    @PreAuthorize(Roles.MANAGERS)
    public ReorderTask get(@PathVariable String id) {
        return service.get(id);
    }

    @PostMapping("/emergency")
    @PreAuthorize(Roles.PHARMACY_MGR)
    public ResponseEntity<ReorderTask> emergency(@Valid @RequestBody RestockService.EmergencyRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.emergency(r, CurrentUser.require()));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize(Roles.INVENTORY)
    public ReorderTask approve(@PathVariable String id, @Valid @RequestBody(required = false) RestockService.DecisionRequest r) {
        return service.approve(id, r == null ? null : r.note(), CurrentUser.require());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize(Roles.INVENTORY)
    public ReorderTask reject(@PathVariable String id, @Valid @RequestBody RestockService.DecisionRequest r) {
        return service.reject(id, r.note(), CurrentUser.require());
    }
}
