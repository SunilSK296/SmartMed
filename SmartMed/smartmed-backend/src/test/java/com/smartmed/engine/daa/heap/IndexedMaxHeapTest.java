package com.smartmed.engine.daa.heap;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IndexedMaxHeapTest {

    /** Minimal heap item for tests. */
    static final class Item implements HeapItem {
        private final String id;
        private double priority;
        private final long created;

        Item(String id, double priority, long created) {
            this.id = id;
            this.priority = priority;
            this.created = created;
        }

        Item(String id, double priority) {
            this(id, priority, 0L);
        }

        @Override public String getId() { return id; }
        @Override public double getPriority() { return priority; }
        @Override public void setPriority(double p) { this.priority = p; }
        @Override public long getCreatedAtMillis() { return created; }
    }

    private static void assertInvariants(IndexedMaxHeap<Item> h) {
        assertTrue(h.isValidHeap(), "heap property violated");
        assertTrue(h.isIndexConsistent(), "index map inconsistent");
    }

    @Test @DisplayName("insert keeps heap property and index map consistent")
    void insertKeepsInvariants() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        double[] ps = {10, 50, 30, 80, 20, 60, 5};
        for (int i = 0; i < ps.length; i++) {
            h.insert(new Item("t" + i, ps[i]));
            assertInvariants(h);
        }
        assertEquals(7, h.size());
        assertEquals("t3", h.peekMax().orElseThrow().getId());
    }

    @Test @DisplayName("insert rejects duplicate ids and null")
    void insertRejectsDuplicates() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        h.insert(new Item("a", 1));
        assertThrows(IllegalArgumentException.class, () -> h.insert(new Item("a", 2)));
        assertThrows(IllegalArgumentException.class, () -> h.insert(null));
        assertEquals(1, h.size());
    }

    @Test @DisplayName("extractMax returns items in descending priority order")
    void extractMaxOrder() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        double[] ps = {42, 7, 99, 15, 63, 28, 71, 3};
        for (int i = 0; i < ps.length; i++) h.insert(new Item("t" + i, ps[i]));
        double previous = Double.MAX_VALUE;
        while (!h.isEmpty()) {
            Item max = h.extractMax();
            assertTrue(max.getPriority() <= previous);
            previous = max.getPriority();
            assertInvariants(h);
            assertFalse(h.contains(max.getId()));
        }
        assertThrows(NoSuchElementException.class, h::extractMax);
    }

    @Test @DisplayName("peekMax is non-destructive and empty-safe")
    void peekMax() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        assertTrue(h.peekMax().isEmpty());
        h.insert(new Item("a", 5));
        h.insert(new Item("b", 9));
        assertEquals("b", h.peekMax().orElseThrow().getId());
        assertEquals(2, h.size());
    }

    @Test @DisplayName("increaseKey moves item to the top and rejects decreases")
    void increaseKey() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 10; i++) h.insert(new Item("t" + i, i * 10));
        h.increaseKey("t0", 500);
        assertEquals("t0", h.peekMax().orElseThrow().getId());
        assertInvariants(h);
        assertThrows(IllegalArgumentException.class, () -> h.increaseKey("t0", 1));
        assertThrows(NoSuchElementException.class, () -> h.increaseKey("nope", 1));
    }

    @Test @DisplayName("updatePriority works in both directions")
    void updatePriorityBothDirections() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 15; i++) h.insert(new Item("t" + i, 100 - i));
        assertEquals("t0", h.peekMax().orElseThrow().getId());
        h.updatePriority("t0", 1);          // decrease the root -> sift down
        assertInvariants(h);
        assertEquals("t1", h.peekMax().orElseThrow().getId());
        h.updatePriority("t14", 1000);      // increase a leaf -> sift up
        assertInvariants(h);
        assertEquals("t14", h.peekMax().orElseThrow().getId());
        assertEquals(1000, h.getTask("t14").orElseThrow().getPriority());
    }

    @Test @DisplayName("delete removes arbitrary items (root, middle, last)")
    void delete() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 20; i++) h.insert(new Item("t" + i, (i * 37) % 101));
        for (String id : new String[]{"t5", "t0", "t19", "t10"}) {
            Item removed = h.delete(id);
            assertEquals(id, removed.getId());
            assertFalse(h.contains(id));
            assertInvariants(h);
        }
        assertEquals(16, h.size());
        assertThrows(NoSuchElementException.class, () -> h.delete("t5"));
    }

    @Test @DisplayName("getTask is an O(1) map lookup returning the live item")
    void getTask() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        Item a = new Item("a", 3);
        h.insert(a);
        assertSame(a, h.getTask("a").orElseThrow());
        assertTrue(h.getTask("zzz").isEmpty());
    }

    @Test @DisplayName("heapify restores the property of a corrupted sub-tree")
    void heapify() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 12; i++) h.insert(new Item("t" + i, 100 - i));
        // corrupt the root priority from outside (priority is mutable) then repair with heapify(0)
        h.getTask("t0").orElseThrow().setPriority(-1);
        assertFalse(h.isValidHeap());
        h.heapify(0);
        assertInvariants(h);
        assertThrows(IndexOutOfBoundsException.class, () -> h.heapify(99));
    }

    @Test @DisplayName("rebuildHeap (Floyd) repairs bulk priority changes in O(n)")
    void rebuildHeap() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        Random r = new Random(7);
        for (int i = 0; i < 200; i++) h.insert(new Item("t" + i, r.nextInt(1000)));
        for (Item it : h.toList()) it.setPriority(r.nextInt(1000)); // bulk external recalculation
        assertFalse(h.isValidHeap());
        h.rebuildHeap();
        assertInvariants(h);
    }

    @Test @DisplayName("rebuildFrom builds from storage and rejects duplicate ids")
    void rebuildFrom() {
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < 50; i++) items.add(new Item("t" + i, (i * 13) % 97));
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        h.rebuildFrom(items);
        assertInvariants(h);
        assertEquals(50, h.size());
        items.add(new Item("t0", 1));
        assertThrows(IllegalArgumentException.class, () -> new IndexedMaxHeap<Item>().rebuildFrom(items));
    }

    @Test @DisplayName("ties are broken by older creation time, then id")
    void tieBreaking() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        h.insert(new Item("new", 50, 2000));
        h.insert(new Item("old", 50, 1000));
        h.insert(new Item("b", 50, 1000));
        assertEquals("b", h.extractMax().getId());   // same time as "old", smaller id wins
        assertEquals("old", h.extractMax().getId());
        assertEquals("new", h.extractMax().getId());
    }

    @Test @DisplayName("sortedDescending does not modify the heap")
    void sortedDescending() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 25; i++) h.insert(new Item("t" + i, (i * 31) % 53));
        List<String> before = h.toList().stream().map(Item::getId).toList();
        List<Item> sorted = h.sortedDescending();
        assertEquals(25, sorted.size());
        for (int i = 1; i < sorted.size(); i++) {
            assertTrue(sorted.get(i - 1).getPriority() >= sorted.get(i).getPriority());
        }
        assertEquals(before, h.toList().stream().map(Item::getId).toList());
        assertInvariants(h);
    }

    @Test @DisplayName("randomised operations match a sorted-list oracle")
    void randomisedAgainstOracle() {
        Random r = new Random(20260611);
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        List<Item> oracle = new ArrayList<>();
        int next = 0;
        for (int step = 0; step < 5000; step++) {
            int op = r.nextInt(5);
            if (op <= 1 || oracle.isEmpty()) {
                Item it = new Item("t" + next, r.nextInt(500), next);
                next++;
                h.insert(it);
                oracle.add(it);
            } else if (op == 2) {
                Item max = h.extractMax();
                Item expected = oracle.stream().max(cmp()).orElseThrow();
                assertSame(expected, max);
                oracle.remove(expected);
            } else if (op == 3) {
                Item victim = oracle.get(r.nextInt(oracle.size()));
                h.updatePriority(victim.getId(), r.nextInt(500));
            } else {
                Item victim = oracle.remove(r.nextInt(oracle.size()));
                assertSame(victim, h.delete(victim.getId()));
            }
            if (step % 100 == 0) assertInvariants(h);
        }
        assertInvariants(h);
        assertEquals(oracle.size(), h.size());
        while (!h.isEmpty()) {
            Item expected = oracle.stream().max(cmp()).orElseThrow();
            assertSame(expected, h.extractMax());
            oracle.remove(expected);
        }
    }

    private static Comparator<Item> cmp() {
        return Comparator.<Item>comparingDouble(Item::getPriority)
                .thenComparing(Comparator.comparingLong(Item::getCreatedAtMillis).reversed())
                .thenComparing(Comparator.comparing(Item::getId).reversed());
    }

    @Test @DisplayName("operation count grows logarithmically (comparisons per insert << n)")
    void complexitySanity() {
        IndexedMaxHeap<Item> h = new IndexedMaxHeap<>();
        int n = 20000;
        Random r = new Random(1);
        for (int i = 0; i < n; i++) h.insert(new Item("t" + i, r.nextDouble()));
        HeapStats s = h.stats();
        // insert is O(log n): average comparisons per insert is far below log2(n)=~14.3 * 2
        assertTrue(s.comparisons() < (long) n * 30, "comparisons=" + s.comparisons());
        assertEquals(n, s.inserts());
        assertInvariants(h);
    }
}
