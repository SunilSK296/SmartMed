package com.smartmed.engine.os.queue;

import static org.junit.jupiter.api.Assertions.*;

import com.smartmed.engine.os.events.StockEvent;
import com.smartmed.engine.os.events.StockEventType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StockEventQueueTest {

    private static QueuedEvent event(String id) {
        StockEvent e = StockEvent.builder(id, StockEventType.CONSUMPTION, "med", 1)
                .department("ICU").user("u1", "staff").build();
        return new QueuedEvent(e, 1, System.nanoTime());
    }

    @Test
    @DisplayName("capacity must be positive")
    void invalidCapacity() {
        assertThrows(IllegalArgumentException.class, () -> new StockEventQueue(0));
        assertThrows(IllegalArgumentException.class, () -> new StockEventQueue(-1));
    }

    @Test
    @DisplayName("bounded offer, size and poll")
    void boundedOfferAndPoll() throws Exception {
        StockEventQueue q = new StockEventQueue(2);
        assertEquals(2, q.capacity());
        assertTrue(q.isEmpty());
        assertEquals(0, q.size());

        assertTrue(q.offer(event("e1")));
        assertEquals(1, q.size());
        assertFalse(q.isEmpty());

        assertTrue(q.offer(event("e2")));
        assertEquals(2, q.size());

        assertFalse(q.offer(event("e3")), "queue must reject when full");
        assertEquals(2, q.size());

        QueuedEvent p1 = q.poll(100);
        assertNotNull(p1);
        assertEquals("e1", p1.event().eventId());
        assertEquals(1, q.size());

        QueuedEvent p2 = q.poll(100);
        assertNotNull(p2);
        assertEquals("e2", p2.event().eventId());
        assertEquals(0, q.size());
        assertTrue(q.isEmpty());

        assertNull(q.poll(10), "poll on empty queue returns null after timeout");
    }

    @Test
    @DisplayName("offerFirst inserts at head and can exceed nominal capacity for in-flight retries")
    void offerFirst() throws Exception {
        StockEventQueue q = new StockEventQueue(2);
        assertTrue(q.offer(event("e1")));
        assertTrue(q.offer(event("e2")));
        assertFalse(q.offer(event("e3")));

        // Retries go to head even if full
        q.offerFirst(event("retry-1"));
        assertEquals(3, q.size());

        QueuedEvent head = q.poll(50);
        assertNotNull(head);
        assertEquals("retry-1", head.event().eventId());

        QueuedEvent next = q.poll(50);
        assertNotNull(next);
        assertEquals("e1", next.event().eventId());
    }

    @Test
    @DisplayName("drainTo and drainAll")
    void drainMethods() {
        StockEventQueue q = new StockEventQueue(10);
        for (int i = 0; i < 5; i++) {
            q.offer(event("e" + i));
        }
        assertEquals(5, q.size());

        List<QueuedEvent> batch = new ArrayList<>();
        int drained = q.drainTo(batch, 3);
        assertEquals(3, drained);
        assertEquals(3, batch.size());
        assertEquals("e0", batch.get(0).event().eventId());
        assertEquals("e1", batch.get(1).event().eventId());
        assertEquals("e2", batch.get(2).event().eventId());
        assertEquals(2, q.size());

        List<QueuedEvent> all = q.drainAll();
        assertEquals(2, all.size());
        assertEquals("e3", all.get(0).event().eventId());
        assertEquals("e4", all.get(1).event().eventId());
        assertEquals(0, q.size());
        assertTrue(q.isEmpty());
    }
}

