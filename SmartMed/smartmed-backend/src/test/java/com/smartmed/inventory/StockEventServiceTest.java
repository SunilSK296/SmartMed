package com.smartmed.inventory;

import static org.junit.jupiter.api.Assertions.*;

import com.smartmed.common.ApiException;
import com.smartmed.engine.os.events.EventResult;
import com.smartmed.engine.os.events.EventStatus;
import com.smartmed.engine.os.events.StockEventType;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class StockEventServiceTest {

    private static EventResult failed(String code) {
        return new EventResult("e", StockEventType.CONSUMPTION, "m", EventStatus.FAILED, 1, 0, List.of(), -1, code, "msg", "w", 1, 1, Instant.now());
    }

    @Test void engineErrorCodesMapToHttpStatuses() {
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, thrown("INSUFFICIENT_STOCK"));
        assertEquals(HttpStatus.BAD_REQUEST, thrown("INVALID_EVENT"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, thrown("QUEUE_FULL"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, thrown("LOCK_TIMEOUT"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, thrown("TRANSIENT_FAILURE"));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, thrown("SOMETHING_ELSE"));
    }

    @Test void successfulOrMissingResultsDoNotThrow() {
        StockEventService.throwIfFailed(null);
        StockEventService.throwIfFailed(new EventResult("e", StockEventType.RECEIPT, "m", EventStatus.COMPLETED, 1, 1, List.of(), 5, null, null, "w", 1, 1, Instant.now()));
    }

    private static HttpStatus thrown(String code) {
        return assertThrows(ApiException.class, () -> StockEventService.throwIfFailed(failed(code))).getStatus();
    }
}
