package com.smartmed.engine.daa.priority;

/**
 * Configurable weights W1..W4 of the priority formula. They are normalised to sum to 1 so that
 * the final score is always on a 0..100 scale regardless of the configured magnitudes.
 */
public record PriorityWeights(double stock, double consumption, double criticality, double expiry) {

    public static final PriorityWeights DEFAULT = new PriorityWeights(0.40, 0.25, 0.20, 0.15);

    public PriorityWeights {
        if (stock < 0 || consumption < 0 || criticality < 0 || expiry < 0) {
            throw new IllegalArgumentException("weights must be >= 0");
        }
        if (stock + consumption + criticality + expiry <= 0) {
            throw new IllegalArgumentException("at least one weight must be > 0");
        }
    }

    public double sum() {
        return stock + consumption + criticality + expiry;
    }

    public PriorityWeights normalised() {
        double s = sum();
        return new PriorityWeights(stock / s, consumption / s, criticality / s, expiry / s);
    }
}
