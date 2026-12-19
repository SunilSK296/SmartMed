package com.smartmed.medicine;

import com.smartmed.engine.daa.priority.Criticality;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Collection 2 - MEDICINES (master record). {@code totalQuantity} is a denormalised sum of the batches,
 * maintained atomically (and idempotently via {@code appliedEventIds}) by the stock ledger.
 */
@Document("medicines")
@CompoundIndex(name = "active_name", def = "{'active': 1, 'name': 1}")
public class Medicine {
    @Id
    public String id;
    @Indexed(unique = true)
    public String code;
    @Indexed
    public String name;
    public String genericName;
    @Indexed
    public String typeId;
    public String form;
    public String strength;
    public String unit;
    public long reorderLevel;
    public long criticalLevel;
    public Criticality criticality = Criticality.MEDIUM;
    public double unitCost;
    public long totalQuantity;
    public double avgDailyConsumption;
    public String preferredSupplierId;
    public boolean active = true;
    /** True for generated demonstration data. */
    public boolean demo;
    public List<String> appliedEventIds = new ArrayList<>();
    public Instant createdAt;
    public Instant updatedAt;
    public String createdBy;
    @Version
    public Long version;
}
