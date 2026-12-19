package com.smartmed.medicine;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("medicine_types")
public class MedicineType {
    @Id
    public String id;
    @Indexed(unique = true)
    public String name;
    public String description;
    public boolean active = true;
    public Instant createdAt;
    @Version
    public Long version;
}
