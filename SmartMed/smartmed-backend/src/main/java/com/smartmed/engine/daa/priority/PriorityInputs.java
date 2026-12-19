package com.smartmed.engine.daa.priority;

import java.util.List;

/**
 * Raw inputs of the priority formula. Supplier lead time is deliberately NOT part of the inputs.
 *
 * @param currentStock           total usable quantity on hand
 * @param reorderLevel           reorder threshold of the medicine (> 0)
 * @param avgDailyConsumption    average units consumed per day (>= 0)
 * @param criticality            clinical criticality
 * @param batches                stock batches with their days-to-expiry
 */
public record PriorityInputs(long currentStock, long reorderLevel, double avgDailyConsumption,
                             Criticality criticality, List<BatchExpiry> batches) {
}
