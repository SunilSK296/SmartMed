package com.smartmed.engine.daa.priority;

public enum Criticality {
    LOW(0.25), MEDIUM(0.50), HIGH(0.75), CRITICAL(1.00);

    private final double factor;

    Criticality(double factor) {
        this.factor = factor;
    }

    public double factor() {
        return factor;
    }
}
