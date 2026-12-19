package com.smartmed.consumption;

import java.time.LocalDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("consumption_allocations")
@CompoundIndex(name = "uq_event_batch", def = "{'eventId': 1, 'batchId': 1}", unique = true)
public class ConsumptionAllocation {
    @Id
    public String id;
    @Indexed
    public String eventId;
    public String medicineId;
    public String batchId;
    public String batchNumber;
    public long quantity;
    public LocalDate expiryDate;
    public boolean demo;
}
