# Restock priority scoring (E2)

```
Priority Score = 100 × ( W1 × StockUrgency
                       + W2 × ConsumptionUrgency
                       + W3 × Criticality
                       + W4 × ExpiryRisk )
```
Every factor is normalised to **[0, 1]**; the weights are normalised so that W1+W2+W3+W4 = 1, so the score is on a
**0 - 100** scale whatever magnitudes are configured. Supplier lead time is **not** an input.

| Factor | Definition | Intuition |
|---|---|---|
| **StockUrgency** | `clamp(1 − stock / (2 × reorderLevel))`; 0 stock → 1 | at the reorder threshold → 0.5; at 2× threshold or more → 0 |
| **ConsumptionUrgency** | `clamp(1 − daysOfCover / horizon)`, `daysOfCover = stock / avgDailyConsumption`, horizon 14 days; no consumption → 0; stock 0 with consumption → 1 | fast-moving medicines run out sooner |
| **Criticality** | LOW 0.25 · MEDIUM 0.50 · HIGH 0.75 · CRITICAL 1.00 | clinical importance (set per medicine) |
| **ExpiryRisk** | `Σ qtyᵢ × clamp((30 − daysToExpiryᵢ)/30) / Σ qtyᵢ` over unexpired batches | share of stock that expires within 30 days, weighted by how close the expiry is |

`stock` = usable (unexpired) quantity; expired batches are excluded (the expiry sweep writes them off).
`avgDailyConsumption` = units consumed in the last 30 days ÷ 30 (from `consumption_log`).

**Default weights** (`smartmed.priority.weights.*`, env `PRIORITY_W_*`): stock 0.40 · consumption 0.25 · criticality 0.20 · expiry 0.15.

### When is a task raised?
`effectiveStock = usable − (units expiring within 30 days)`. A task is opened/updated when `effectiveStock ≤ reorderLevel`.
When stock recovers (receipt or correction) an *OPEN, non-emergency* task is cancelled automatically. A rejected request is not
re-created automatically for 24 h (`smartmed.restock.rejection-cooldown-hours`); an emergency always can be.
Suggested order quantity = `max(3 × reorderLevel, 30 days × avgDailyConsumption) − effectiveStock`.

### Emergency override
A Pharmacy Manager can raise an emergency for any medicine with a reason (≥ 10 characters) and an optional manual score
(default 1000). The effective priority is `max(manualOverride, computedScore)`: the override survives later recalculations,
the reason and user are stored on the task and in the audit log, and the task goes to the top of the heap (`increaseKey`).

### Heap complexity (verified by `IndexedMaxHeapTest`, incl. a 5,000-step randomised comparison with a sorted-list oracle)
| Operation | Complexity | | Operation | Complexity |
|---|---|---|---|---|
| insert | O(log4 n) | | updatePriority / increaseKey | O(log4 n) |
| extractMax | O(4 log4 n) | | delete(id) | O(4 log4 n) |
| peekMax | O(1) | | getTask(id) | O(1) average (direct addressing + flat open-addressing table) |
| heapify(i) | O(4 log4 n) | | rebuildHeap() | O(n) (Floyd) |

Ordering is total and deterministic: higher priority first, ties → older task first, then id.

### Worked example (default weights)
Insulin (CRITICAL, reorder 80), stock 22, 12 units/day, nearest expiry 60 days:
stock urgency `1 − 22/160 = 0.8625`; days of cover `22/12 = 1.83` → consumption urgency `1 − 1.83/14 = 0.869`;
criticality `1.0`; expiry risk `0` → score = 100 × (0.4×0.8625 + 0.25×0.869 + 0.2×1.0) = **76.23** (asserted by `PriorityCalculatorTest.workedExampleFromTheDocumentation`).
