package com.smartmed.users;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.smartmed.security.Role;
import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Collection 3 - USERS. */
@Document("users")
public class User {
    @Id
    public String id;
    @Indexed(unique = true)
    public String username;
    @Indexed(unique = true)
    public String email;
    public String fullName;
    @JsonIgnore
    public String passwordHash;
    public Role role;
    public String department;
    public boolean active = true;
    public boolean demo;
    public Instant createdAt;
    public Instant lastLoginAt;
    @Version
    public Long version;
}
