package com.smartmed.supplier;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Collection 9 - SUPPLIERS. {@code leadTimeDays} is informational only and not used by the priority score. */
@Document("suppliers")
public class Supplier {
    @Id
    public String id;
    @Indexed(unique = true)
    public String name;
    public String contactPerson;
    public String email;
    public String phone;
    public String address;
    public int leadTimeDays;
    public boolean active = true;
    public boolean demo;
    public Instant createdAt;
    @Version
    public Long version;
}
