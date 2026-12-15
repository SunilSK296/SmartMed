package com.smartmed.auth;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LoginAttemptTrackerTest {

    @Test void locksAtFiveFailuresIsCaseInsensitiveAndPerUser() {
        LoginAttemptTracker t = new LoginAttemptTracker();
        for (int i = 0; i < 4; i++) t.failed("Alice");
        assertFalse(t.isLocked("alice"));
        t.failed("ALICE");
        assertTrue(t.isLocked("alice"));
        assertFalse(t.isLocked("bob"));
        t.succeeded("alice");
        assertFalse(t.isLocked("alice"));
    }
}
