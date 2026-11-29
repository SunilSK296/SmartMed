package com.smartmed.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Simple brute-force protection: 5 consecutive failures lock the username for 15 minutes. */
@Component
public class LoginAttemptTracker {

    static final int MAX_FAILURES = 5;
    static final Duration LOCK = Duration.ofMinutes(15);

    private record State(int failures, Instant lockedUntil) { }

    private final Map<String, State> states = new ConcurrentHashMap<>();

    public boolean isLocked(String username) {
        State s = states.get(username.toLowerCase());
        return s != null && s.lockedUntil() != null && s.lockedUntil().isAfter(Instant.now());
    }

    public void failed(String username) {
        states.merge(username.toLowerCase(), new State(1, null), (old, n) -> {
            int f = old.failures() + 1;
            return new State(f, f >= MAX_FAILURES ? Instant.now().plus(LOCK) : null);
        });
    }

    public void succeeded(String username) {
        states.remove(username.toLowerCase());
    }
}
