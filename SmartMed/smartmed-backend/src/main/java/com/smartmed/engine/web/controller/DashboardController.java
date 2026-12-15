package com.smartmed.engine.web.controller;

import com.smartmed.common.PageResponse;
import com.smartmed.inventory.DashboardService;
import com.smartmed.inventory.InventoryMonitorService;
import com.smartmed.inventory.LowStockAlert;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Roles;
import java.util.Map;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class DashboardController {

    private final DashboardService dashboard;
    private final InventoryMonitorService monitor;

    public DashboardController(DashboardService dashboard, InventoryMonitorService monitor) {
        this.dashboard = dashboard;
        this.monitor = monitor;
    }

    /** Role-aware: Pharmacy Staff do not receive restock / procurement figures. */
    @GetMapping("/dashboard/summary")
    @PreAuthorize(Roles.ANY)
    public DashboardService.Summary summary() {
        return dashboard.summary(CurrentUser.require().role());
    }

    @GetMapping("/dashboard/stock-alerts")
    @PreAuthorize(Roles.ANY)
    public PageResponse<LowStockAlert> alerts(@RequestParam(required = false) String type,
                                              @RequestParam(required = false) String status,
                                              @PageableDefault(size = 50, sort = "createdAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(dashboard.alertPage(type, status, pageable));
    }

    @GetMapping("/dashboard/analytics")
    @PreAuthorize(Roles.MANAGERS)
    public DashboardService.Analytics analytics(@RequestParam(defaultValue = "30") int days) {
        return dashboard.analytics(days);
    }

    /** Writes off expired batches through the engine and refreshes alerts (also runs hourly). */
    @PostMapping("/inventory/expiry-sweep")
    @PreAuthorize(Roles.INVENTORY)
    public Map<String, Object> sweep() {
        return Map.of("writeOffEventsSubmitted", monitor.sweepExpired());
    }

    @PostMapping("/inventory/evaluate")
    @PreAuthorize(Roles.MANAGERS)
    public Map<String, Object> evaluate() {
        monitor.evaluateAll();
        return Map.of("evaluated", true);
    }
}
