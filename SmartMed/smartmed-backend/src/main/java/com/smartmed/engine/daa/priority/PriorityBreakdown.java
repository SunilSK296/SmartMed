package com.smartmed.engine.daa.priority;

/** The four normalised factors (each 0..1), the weights used and the resulting 0..100 score. */
public record PriorityBreakdown(double stockUrgency, double consumptionUrgency, double criticality,
                                double expiryRisk, PriorityWeights weights, double score) {
}
