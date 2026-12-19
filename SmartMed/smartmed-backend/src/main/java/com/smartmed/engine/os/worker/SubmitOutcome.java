package com.smartmed.engine.os.worker;

public enum SubmitOutcome {
    /** Event was registered and queued. */
    ACCEPTED,
    /** An event with the same id is already known; nothing was queued. */
    DUPLICATE,
    /** Queue is full; the event was not queued (resubmit later). */
    QUEUE_FULL
}
