package com.smartmed.engine.daa.scheduler;

import com.smartmed.engine.daa.heap.HeapItem;
import com.smartmed.engine.daa.priority.PriorityBreakdown;

/** A restock task as held by the heap. {@code priority} is the effective score (emergency aware). */
public class RestockTaskNode implements HeapItem {

    private final String id;
    private final String medicineId;
    private final String medicineName;
    private final long createdAtMillis;
    private double priority;
    private double computedScore;
    private boolean emergency;
    private Double manualOverride;
    private String emergencyReason;
    private String emergencyBy;
    private PriorityBreakdown breakdown;

    public RestockTaskNode(String id, String medicineId, String medicineName, long createdAtMillis,
                           double computedScore, PriorityBreakdown breakdown) {
        this.id = id;
        this.medicineId = medicineId;
        this.medicineName = medicineName;
        this.createdAtMillis = createdAtMillis;
        this.computedScore = computedScore;
        this.priority = computedScore;
        this.breakdown = breakdown;
    }

    @Override public String getId() { return id; }
    @Override public double getPriority() { return priority; }
    @Override public void setPriority(double priority) { this.priority = priority; }
    @Override public long getCreatedAtMillis() { return createdAtMillis; }

    public String getMedicineId() { return medicineId; }
    public String getMedicineName() { return medicineName; }
    public double getComputedScore() { return computedScore; }
    public boolean isEmergency() { return emergency; }
    public Double getManualOverride() { return manualOverride; }
    public String getEmergencyReason() { return emergencyReason; }
    public String getEmergencyBy() { return emergencyBy; }
    public PriorityBreakdown getBreakdown() { return breakdown; }

    public void setComputed(double computedScore, PriorityBreakdown breakdown) {
        this.computedScore = computedScore;
        this.breakdown = breakdown;
        this.priority = effective();
    }

    public void setEmergency(boolean emergency, Double override, String reason, String by) {
        this.emergency = emergency;
        this.manualOverride = override;
        this.emergencyReason = reason;
        this.emergencyBy = by;
        this.priority = effective();
    }

    /** Effective priority = manual override for emergencies (never below the computed score). */
    public double effective() {
        return emergency && manualOverride != null ? Math.max(manualOverride, computedScore) : computedScore;
    }
}
