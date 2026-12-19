package com.smartmed.restock;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Collection 8 - REORDER_TASKS. The OPEN tasks are mirrored in the in-memory Indexed Max-Heap and are
 * used to rebuild it after a restart. {@code activeKey} (sparse unique) enforces one active task per medicine.
 */
@Document("reorder_tasks")
@CompoundIndex(name = "status_priority", def = "{'status': 1, 'priorityScore': -1}")
public class ReorderTask {
    @Id
    public String id;
    @Indexed(unique = true, sparse = true)
    public String activeKey;
    @Indexed
    public String medicineId;
    public String medicineName;
    public TaskStatus status = TaskStatus.OPEN;
    public double computedScore;
    public double priorityScore;
    public double stockUrgency;
    public double consumptionUrgency;
    public double criticalityFactor;
    public double expiryRisk;
    public long currentStock;
    public long reorderLevel;
    public long suggestedQuantity;
    public String trigger;
    public boolean emergency;
    public Double manualOverride;
    public String emergencyReason;
    public String emergencyBy;
    public String decidedBy;
    public Instant decidedAt;
    public String decisionNote;
    public String purchaseOrderId;
    public boolean demo;
    public Instant createdAt;
    public Instant updatedAt;
    @Version
    public Long version;
}
