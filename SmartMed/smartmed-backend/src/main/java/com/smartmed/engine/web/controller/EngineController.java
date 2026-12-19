package com.smartmed.engine.web.controller;

import com.smartmed.engine.daa.scheduler.HeapSnapshot;
import com.smartmed.engine.daa.scheduler.RestockPriorityScheduler;
import com.smartmed.engine.os.worker.OsMetrics;
import com.smartmed.engine.os.worker.StockEngine;
import com.smartmed.engine.web.DemoScenarioService;
import com.smartmed.engine.web.EngineStatusService;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.restock.RestockService;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Roles;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Monitoring and demonstration endpoints of the four engines. */
@RestController
@RequestMapping("/api/v1/engines")
@PreAuthorize(Roles.MANAGERS)
public class EngineController {

    private final EngineStatusService status;
    private final StockEngine engine;
    private final RestockPriorityScheduler scheduler;
    private final RestockService restock;
    private final DemoScenarioService demo;

    public EngineController(EngineStatusService status, StockEngine engine, RestockPriorityScheduler scheduler,
                            RestockService restock, DemoScenarioService demo) {
        this.status = status;
        this.engine = engine;
        this.scheduler = scheduler;
        this.restock = restock;
        this.demo = demo;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return status.status();
    }

    /** E1: worker threads, queue length, processing/completed/failed/duplicate counters, latency. */
    @GetMapping("/os/metrics")
    public OsMetrics osMetrics() {
        return engine.metrics();
    }

    /** E2: the live Indexed Max-Heap (array + tree links + operation log). */
    @GetMapping("/daa/heap")
    public HeapSnapshot heap() {
        return scheduler.snapshot();
    }

    /** E2: restock tasks in the order the heap serves them. */
    @GetMapping("/daa/tasks")
    public List<Dtos.TaskView> tasks() {
        List<Dtos.TaskView> out = new ArrayList<>();
        int rank = 1;
        for (var t : restock.priorityQueue()) {
            out.add(new Dtos.TaskView(rank++, t));
        }
        return out;
    }

    @PostMapping("/daa/recalculate")
    public Map<String, Object> recalculate() {
        return Map.of("recalculatedTasks", restock.recalculateAllOpen(), "validHeap", scheduler.snapshot().validHeap());
    }

    @PostMapping("/daa/rebuild")
    public Map<String, Object> rebuild() {
        return Map.of("rebuiltFromPersistedTasks", restock.rebuildHeap());
    }

    /** Runs a live demonstration: concurrent, duplicate, insufficient, fefo, rollback, notification-retry. */
    @PostMapping("/os/demo/{scenario}")
    public DemoScenarioService.Report demo(@PathVariable String scenario) {
        return demo.run(scenario, CurrentUser.require());
    }
}
