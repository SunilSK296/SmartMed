package com.smartmed.engine.database.transaction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FailureInjectorTest {

    @Test
    void shouldNotFailWhenNoRuleIsArmed() {
        FailureInjector injector = new FailureInjector();
        assertDoesNotThrow(() ->
            injector.check(FailureInjector.AFTER_FIRST_BATCH, "event-1"));
    }

    @Test
    void shouldThrowWhenFailureRuleIsArmed() {
        FailureInjector injector = new FailureInjector();
        injector.arm("event-1", 1);

        assertThrows(InjectedFailureException.class, () ->
            injector.check(FailureInjector.AFTER_FIRST_BATCH, "event-1"));
    }

    @Test
    void shouldFailOnlyConfiguredNumberOfTimes() {
        FailureInjector injector = new FailureInjector();
        injector.arm("event-1", 1);

        assertThrows(InjectedFailureException.class, () ->
            injector.check(FailureInjector.AFTER_FIRST_BATCH, "event-1"));

        assertDoesNotThrow(() ->
            injector.check(FailureInjector.AFTER_FIRST_BATCH, "event-1"));
    }

    @Test
    void shouldNotFailAtDifferentFailurePoint() {
        FailureInjector injector = new FailureInjector();
        injector.arm("event-1", 1);

        assertDoesNotThrow(() ->
            injector.check("different-point", "event-1"));
    }

    @Test
    void shouldNotFailForDifferentEventId() {
        FailureInjector injector = new FailureInjector();
        injector.arm("event-1", 1);

        assertDoesNotThrow(() ->
            injector.check(FailureInjector.AFTER_FIRST_BATCH, "event-2"));
    }

    @Test
    void shouldStopFailingAfterDisarm() {
        FailureInjector injector = new FailureInjector();
        injector.arm("event-1", 2);
        injector.disarm("event-1");

        assertDoesNotThrow(() ->
            injector.check(FailureInjector.AFTER_FIRST_BATCH, "event-1"));
    }
}
