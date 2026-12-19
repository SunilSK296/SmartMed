package com.smartmed.consumption;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Collection 5 - CONSUMPTION_LOG (one row per completed consumption event). */
@Document("consumption_log")
@CompoundIndexes({
        @CompoundIndex(name = "medicine_time", def = "{'medicineId': 1, 'consumedAt': -1}"),
        @CompoundIndex(name = "department_time", def = "{'department': 1, 'consumedAt': -1}")
})
public class ConsumptionLog {
    @Id
    public String id;
    @Indexed(unique = true)
    public String eventId;
    public String medicineId;
    public String medicineName;
    public long quantity;
    public String department;
    @Indexed
    public String userId;
    public String username;
    @Indexed
    public Instant consumedAt;
    public Instant recordedAt;
    public int allocationCount;
    public boolean demo;
}
