package com.smartmed.engine.daa.scheduler;

import static org.junit.jupiter.api.Assertions.*;

import com.smartmed.engine.daa.scheduler.HeapSnapshot.RestockTaskNodeView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RestockPrioritySchedulerTest {

    private static RestockTaskNode node(String id, double score, long t) {
        return new RestockTaskNode(id, "m-" + id, "Med " + id, t, score, null);
    }

    @Test void insertAndExtractHighest() {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        s.insert(node("a", 30, 1));
        s.insert(node("b", 80, 2));
        s.insert(node("c", 55, 3));
        assertEquals("b", s.peekHighest().orElseThrow().taskId());
        assertEquals("b", s.extractHighest().orElseThrow().taskId());
        assertEquals("c", s.extractHighest().orElseThrow().taskId());
        assertEquals(1, s.size());
    }

    @Test void recalculationMovesTaskAndKeepsEmergencyOverride() {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        s.insert(node("a", 30, 1));
        s.insert(node("b", 60, 2));
        s.markEmergency("a", 500, "outbreak", "pm");
        assertEquals("a", s.peekHighest().orElseThrow().taskId());
        assertEquals(500, s.get("a").orElseThrow().priority());
        s.recalculate("a", 10, null);                       // computed drops, override must stay
        assertEquals(500, s.get("a").orElseThrow().priority());
        assertEquals(10, s.get("a").orElseThrow().computedScore());
        s.recalculate("b", 95, null);
        assertEquals("a", s.peekHighest().orElseThrow().taskId());
        assertTrue(s.recalculate("missing", 1, null).isEmpty());
    }

    @Test void emergencyTracksReasonAndUser() {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        s.insert(node("a", 30, 1));
        RestockTaskNodeView v = s.markEmergency("a", 900, "ICU surge", "manager1").orElseThrow();
        assertTrue(v.emergency());
        assertEquals("ICU surge", v.emergencyReason());
        assertEquals("manager1", v.emergencyBy());
    }

    @Test void removeAndSortedOrder() {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        for (int i = 0; i < 10; i++) s.insert(node("t" + i, i * 9 % 17, i));
        assertTrue(s.remove("t3", "approved").isPresent());
        assertTrue(s.remove("t3", "approved").isEmpty());
        List<RestockTaskNodeView> sorted = s.sorted();
        assertEquals(9, sorted.size());
        for (int i = 1; i < sorted.size(); i++) assertTrue(sorted.get(i - 1).priority() >= sorted.get(i).priority());
    }

    @Test void snapshotReflectsRealStateAndLog() {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        s.insert(node("a", 10, 1));
        s.insert(node("b", 20, 2));
        s.insert(node("c", 30, 3));
        s.extractHighest();
        HeapSnapshot snap = s.snapshot();
        assertEquals(2, snap.size());
        assertTrue(snap.validHeap());
        assertTrue(snap.indexConsistent());
        assertEquals(-1, snap.array().get(0).parent());
        assertEquals("b", snap.highest().taskId());
        assertEquals("EXTRACT_MAX", snap.operations().get(0).type());   // newest first
        assertEquals(4, snap.operations().size());
        assertEquals(3, snap.stats().inserts());
    }

    @Test void rebuildReconstructsFromPersistedTasks() {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        List<RestockTaskNode> nodes = new ArrayList<>();
        for (int i = 0; i < 40; i++) nodes.add(node("t" + i, (i * 7) % 41, i));
        s.rebuild(nodes);
        assertEquals(40, s.size());
        assertTrue(s.snapshot().validHeap());
        assertTrue(s.snapshot().indexConsistent());
        assertEquals("REBUILD", s.snapshot().operations().get(0).type());
    }

    @Test void concurrentMutationsKeepHeapConsistent() throws Exception {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        int perThread = 250;
        CountDownLatch done = new CountDownLatch(8);
        for (int t = 0; t < 8; t++) {
            final int tid = t;
            pool.submit(() -> {
                for (int i = 0; i < perThread; i++) {
                    String id = "t" + tid + "-" + i;
                    s.insert(node(id, (tid * 31 + i * 17) % 100, i));
                    if (i % 3 == 0) s.recalculate(id, (i * 13) % 100, null);
                    if (i % 5 == 0) s.remove(id, "done");
                }
                done.countDown();
            });
        }
        assertTrue(done.await(20, TimeUnit.SECONDS));
        pool.shutdown();
        HeapSnapshot snap = s.snapshot();
        assertTrue(snap.validHeap());
        assertTrue(snap.indexConsistent());
        assertEquals(8 * (perThread - perThread / 5), snap.size());
    }

    @Test void insertingPreMarkedEmergencyNodeUsesEffectivePriority() {
        RestockPriorityScheduler s = new RestockPriorityScheduler();
        s.insert(node("normal", 85, 1));
        RestockTaskNode emergency = node("emerg", 20, 2);
        emergency.setEmergency(true, 500.0, "ICU shortage", "manager");
        assertEquals(500.0, emergency.getPriority());
        s.insert(emergency);
        assertEquals("emerg", s.peekHighest().orElseThrow().taskId());
        assertEquals(500.0, s.peekHighest().orElseThrow().priority());
    }
}
