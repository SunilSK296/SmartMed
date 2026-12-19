package com.smartmed.engine.os.worker;

import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import java.util.concurrent.CompletableFuture;

public record SubmitResult(SubmitOutcome outcome, String eventId, EventStatus currentStatus,
                           CompletableFuture<EventResult> future) {
}
