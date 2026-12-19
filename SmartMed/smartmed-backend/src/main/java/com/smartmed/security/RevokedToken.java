package com.smartmed.security;

import java.util.Date;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("revoked_tokens")
public class RevokedToken {
    @Id
    public String jti;
    @Indexed(expireAfterSeconds = 0)
    public Date expiresAt;

    public RevokedToken() {
    }

    public RevokedToken(String jti, Date expiresAt) {
        this.jti = jti;
        this.expiresAt = expiresAt;
    }
}
