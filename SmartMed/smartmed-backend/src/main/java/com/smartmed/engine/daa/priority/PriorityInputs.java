package com.smartmed.engine.daa.priority;

import java.util.List;

public record PriorityInputs(long currentStock, long reorderLevel, double avgDailyConsumption,
                             Criticality criticality, List<BatchExpiry> batches) {
}
