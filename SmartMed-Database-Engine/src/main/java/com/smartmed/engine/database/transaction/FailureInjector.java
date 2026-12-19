package com.smartmed.engine.database.transaction;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * Fault injection used only by the "transaction rollback" demonstration: it makes the ledger fail
 * <i>after the first batch has already been decremented</i>, proving that the partial update is rolled back.
 */
@Component
public class FailureInjector {

    public static final String AFTER_FIRST_BATCH = "after-first-batch";

    private final Map<String, AtomicInteger> rules = new ConcurrentHashMap<>();

    public void arm(String eventId, int times) {
        rules.put(eventId, new AtomicInteger(times));
    }

    public void disarm(String eventId) {
        rules.remove(eventId);
    }

    /** Throws {@link InjectedFailureException} if a rule is armed for this event at this point. */
    public void check(String point, String eventId) {
        if (rules.isEmpty() || !AFTER_FIRST_BATCH.equals(point)) {
            return;
        }
        AtomicInteger left = rules.get(eventId);
        if (left != null && left.getAndDecrement() > 0) {
            throw new InjectedFailureException("Injected failure at '" + point + "' for event " + eventId);
        }
    }
}
