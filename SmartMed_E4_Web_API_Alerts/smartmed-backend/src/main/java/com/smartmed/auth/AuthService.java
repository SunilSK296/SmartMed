package com.smartmed.auth;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.UserRepository;
import com.smartmed.security.AuthUser;
import com.smartmed.security.JwtService;
import com.smartmed.security.RevokedToken;
import com.smartmed.users.User;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    public record LoginResult(String token, Instant expiresAt, User user) { }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final MongoTemplate mongo;
    private final AuditService audit;
    private final LoginAttemptTracker attempts;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt, MongoTemplate mongo,
                       AuditService audit, LoginAttemptTracker attempts) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.mongo = mongo;
        this.audit = audit;
        this.attempts = attempts;
    }

    public LoginResult login(String username, String password) {
        if (attempts.isLocked(username)) {
            audit.logAs(null, username, "SECURITY", "LOGIN_BLOCKED", "User", username, null, null, Map.of());
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                    "Too many failed attempts. Try again in 15 minutes.");
        }
        User u = users.findByUsername(username).filter(x -> x.active)
                .filter(x -> encoder.matches(password, x.passwordHash)).orElse(null);
        if (u == null) {
            attempts.failed(username);
            audit.logAs(null, username, "SECURITY", "LOGIN_FAILED", "User", username, null, null, Map.of());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Invalid username or password");
        }
        attempts.succeeded(username);
        u.lastLoginAt = Instant.now();
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(u.id)),
                new org.springframework.data.mongodb.core.query.Update().set("lastLoginAt", u.lastLoginAt), User.class);
        JwtService.Issued t = jwt.issue(new AuthUser(u.id, u.username, u.fullName, u.role));
        audit.logAs(u.id, u.username, "SECURITY", "LOGIN", "User", u.id, null, null, Map.of("role", u.role.name()));
        return new LoginResult(t.token(), t.expiresAt(), u);
    }

    /** Revokes the presented token until its natural expiry. */
    public void logout(String bearerToken) {
        if (bearerToken == null) {
            return;
        }
        jwt.parse(bearerToken).ifPresent(p -> {
            mongo.save(new RevokedToken(p.jti(), Date.from(p.expiresAt())));
            audit.logAs(p.user().id(), p.user().username(), "SECURITY", "LOGOUT", "User", p.user().id(), null, null,
                    Map.of());
        });
    }
}
