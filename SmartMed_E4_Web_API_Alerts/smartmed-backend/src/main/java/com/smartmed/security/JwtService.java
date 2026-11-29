package com.smartmed.security;

import com.smartmed.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/** Issues and validates HS256 JWTs. Every token has a unique {@code jti} so it can be revoked on logout. */
@Service
public class JwtService {

    private final SecretKey key;
    private final java.time.Duration expiration;

    public JwtService(AppProperties props) {
        byte[] secret = props.jwt().secret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) {
            throw new IllegalStateException("smartmed.jwt.secret must be at least 32 characters");
        }
        this.key = Keys.hmacShaKeyFor(secret);
        this.expiration = props.jwt().expiration();
    }

    public record Issued(String token, Instant expiresAt) { }

    public record Parsed(String jti, Instant expiresAt, AuthUser user) { }

    public Issued issue(AuthUser user) {
        Instant now = Instant.now();
        Instant exp = now.plus(expiration);
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(user.id())
                .claim("username", user.username())
                .claim("name", user.fullName())
                .claim("role", user.role().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(key)
                .compact();
        return new Issued(token, exp);
    }

    /** @return empty if the token is malformed, tampered with or expired */
    public Optional<Parsed> parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            AuthUser u = new AuthUser(c.getSubject(), c.get("username", String.class), c.get("name", String.class),
                    Role.valueOf(c.get("role", String.class)));
            return Optional.of(new Parsed(c.getId(), c.getExpiration().toInstant(), u));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
