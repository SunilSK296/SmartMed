package com.smartmed.engine.web.notification;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/** Demo hook: makes the next N delivery attempts fail so that the retry mechanism can be observed. */
@Component
public class NotificationFailureSimulator {

    private final AtomicInteger remaining = new AtomicInteger();

    public void failNext(int attempts) {
        remaining.set(Math.max(0, attempts));
    }

    /** @return true if this attempt must fail (and consumes one planned failure) */
    public boolean shouldFail() {
        while (true) {
            int r = remaining.get();
            if (r <= 0) {
                return false;
            }
            if (remaining.compareAndSet(r, r - 1)) {
                return true;
            }
        }
    }

    public int pendingFailures() {
        return remaining.get();
    }
}
