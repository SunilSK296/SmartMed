package com.smartmed.engine.daa.priority;

public record PriorityBreakdown(double stockUrgency, double consumptionUrgency, double criticality,
                                double expiryRisk, PriorityWeights weights, double score) {
}
