package com.smartmed.engine.daa.priority;

/** Clinical criticality of a medicine, mapped to a normalised 0..1 factor. */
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
