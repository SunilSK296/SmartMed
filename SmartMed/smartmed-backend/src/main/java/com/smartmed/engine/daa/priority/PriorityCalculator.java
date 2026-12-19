package com.smartmed.engine.daa.priority;

import java.util.List;

/**
 * Weighted restock priority:
 *
 * <pre>
 * Score = 100 * ( W1*StockUrgency + W2*ConsumptionUrgency + W3*Criticality + W4*ExpiryRisk )
 * with W1+W2+W3+W4 normalised to 1 and every factor normalised to [0,1].
 *
 * StockUrgency       = clamp( 1 - stock / (2 * reorderLevel) )          0 stock -> 1, at threshold -> 0.5, >= 2x threshold -> 0
 * ConsumptionUrgency = clamp( 1 - daysOfCover / coverHorizon )          daysOfCover = stock / avgDailyConsumption
 *                      (no consumption -> 0; stock 0 with consumption -> 1)
 * Criticality        = LOW .25 | MEDIUM .50 | HIGH .75 | CRITICAL 1.0
 * ExpiryRisk         = sum(qty_i * proximity_i) / sum(qty_i)            proximity_i = clamp((30 - daysToExpiry_i)/30)
 *                      (expired batches have proximity 1; no batches -> 0)
 * </pre>
 */
public final class PriorityCalculator {

    public static final int EXPIRY_WINDOW_DAYS = 30;
    public static final double DEFAULT_COVER_HORIZON_DAYS = 14.0;

    private final PriorityWeights weights;
    private final double coverHorizonDays;

    public PriorityCalculator(PriorityWeights weights, double coverHorizonDays) {
        if (coverHorizonDays <= 0) {
            throw new IllegalArgumentException("coverHorizonDays must be > 0");
        }
        this.weights = weights.normalised();
        this.coverHorizonDays = coverHorizonDays;
    }

    public PriorityCalculator(PriorityWeights weights) {
        this(weights, DEFAULT_COVER_HORIZON_DAYS);
    }

    public PriorityCalculator() {
        this(PriorityWeights.DEFAULT);
    }

    public PriorityWeights weights() {
        return weights;
    }

    public PriorityBreakdown calculate(PriorityInputs in) {
        double stockU = stockUrgency(in.currentStock(), in.reorderLevel());
        double consU = consumptionUrgency(in.currentStock(), in.avgDailyConsumption());
        double crit = in.criticality() == null ? Criticality.MEDIUM.factor() : in.criticality().factor();
        double exp = expiryRisk(in.batches());
        double score = 100.0 * (weights.stock() * stockU + weights.consumption() * consU
                + weights.criticality() * crit + weights.expiry() * exp);
        return new PriorityBreakdown(stockU, consU, crit, exp, weights, round(score));
    }

    public static double stockUrgency(long stock, long reorderLevel) {
        if (stock <= 0) {
            return 1.0;
        }
        if (reorderLevel <= 0) {
            return 0.0;
        }
        return clamp(1.0 - (double) stock / (2.0 * reorderLevel));
    }

    public double consumptionUrgency(long stock, double avgDailyConsumption) {
        if (avgDailyConsumption <= 0) {
            return 0.0;
        }
        if (stock <= 0) {
            return 1.0;
        }
        double daysOfCover = stock / avgDailyConsumption;
        return clamp(1.0 - daysOfCover / coverHorizonDays);
    }

    public static double expiryRisk(List<BatchExpiry> batches) {
        if (batches == null || batches.isEmpty()) {
            return 0.0;
        }
        double total = 0;
        double weighted = 0;
        for (BatchExpiry b : batches) {
            if (b.quantity() <= 0) {
                continue;
            }
            total += b.quantity();
            weighted += b.quantity() * clamp((EXPIRY_WINDOW_DAYS - (double) b.daysToExpiry()) / EXPIRY_WINDOW_DAYS);
        }
        return total == 0 ? 0.0 : clamp(weighted / total);
    }

    private static double clamp(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
