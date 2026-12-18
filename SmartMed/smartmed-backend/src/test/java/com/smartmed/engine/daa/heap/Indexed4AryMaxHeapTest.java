package com.smartmed.engine.daa.heap;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Dedicated test suite for the Indexed 4-ary Max Heap (4-ary Indexed Priority Queue).
 *
 * Verifies all 12 core requirements, 4-ary indexing formulas, child comparisons,
 * centralized hash map synchronization, and the comprehensive 4-invariant validation function.
 */
class Indexed4AryMaxHeapTest {

    /** Medicine heap item for testing. */
    static final class MedicineItem implements HeapItem {
        private final String medicineId;
        private double priority;
        private final long createdAtMillis;

        MedicineItem(String medicineId, double priority, long createdAtMillis) {
            this.medicineId = medicineId;
            this.priority = priority;
            this.createdAtMillis = createdAtMillis;
        }

        MedicineItem(String medicineId, double priority) {
            this(medicineId, priority, 0L);
        }

        @Override public String getId() { return medicineId; }
        @Override public double getPriority() { return priority; }
        @Override public void setPriority(double priority) { this.priority = priority; }
        @Override public long getCreatedAtMillis() { return createdAtMillis; }

        @Override public String toString() {
            return medicineId + " (p=" + priority + ", t=" + createdAtMillis + ")";
        }
    }

    private static void assertAllInvariants(IndexedMaxHeap<MedicineItem> heap) {
        assertTrue(heap.isValidHeap(), "Heap property violated: parent < child");
        assertTrue(heap.isIndexConsistent(), "Index map is inconsistent with array positions");
        assertTrue(heap.validate(), "Comprehensive 4-invariant validation failed");
    }

    // ==================================================================
    // 0. 4-Ary Index Formulas Verification
    // ==================================================================

    @Test
    @DisplayName("0. 4-ary indexing formulas match parent = (i-1)/4 and children = 4*i + {1,2,3,4}")
    void verifyIndexingFormulas() {
        assertEquals(-1, IndexedMaxHeap.parentOf(0));
        assertEquals(0, IndexedMaxHeap.parentOf(1));
        assertEquals(0, IndexedMaxHeap.parentOf(2));
        assertEquals(0, IndexedMaxHeap.parentOf(3));
        assertEquals(0, IndexedMaxHeap.parentOf(4));

        assertEquals(1, IndexedMaxHeap.parentOf(5));
        assertEquals(1, IndexedMaxHeap.parentOf(6));
        assertEquals(1, IndexedMaxHeap.parentOf(7));
        assertEquals(1, IndexedMaxHeap.parentOf(8));

        assertEquals(2, IndexedMaxHeap.parentOf(9));
        assertEquals(2, IndexedMaxHeap.parentOf(10));
        assertEquals(2, IndexedMaxHeap.parentOf(11));
        assertEquals(2, IndexedMaxHeap.parentOf(12));

        for (int i = 0; i < 50; i++) {
            int c1 = IndexedMaxHeap.child1Of(i);
            int c2 = IndexedMaxHeap.child2Of(i);
            int c3 = IndexedMaxHeap.child3Of(i);
            int c4 = IndexedMaxHeap.child4Of(i);

            assertEquals(4 * i + 1, c1);
            assertEquals(4 * i + 2, c2);
            assertEquals(4 * i + 3, c3);
            assertEquals(4 * i + 4, c4);

            assertEquals(i, IndexedMaxHeap.parentOf(c1));
            assertEquals(i, IndexedMaxHeap.parentOf(c2));
            assertEquals(i, IndexedMaxHeap.parentOf(c3));
            assertEquals(i, IndexedMaxHeap.parentOf(c4));

            int[] children = IndexedMaxHeap.childrenOf(i);
            assertArrayEquals(new int[]{c1, c2, c3, c4}, children);
        }
    }

    // ==================================================================
    // 1. Insert Multiple Medicines & Verify Root
    // ==================================================================

    @Test
    @DisplayName("1. Insert multiple medicines and verify that the highest priority is always at the root")
    void test1_insertMultipleAndVerifyRoot() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        double[] scores = {45.0, 12.0, 89.5, 34.0, 99.0, 67.5, 23.0, 78.0, 91.2, 5.0, 56.0};

        for (int i = 0; i < scores.length; i++) {
            h.insert(new MedicineItem("med-" + i, scores[i]));
            assertAllInvariants(h);
        }

        assertEquals(scores.length, h.size());
        MedicineItem root = h.peekMax().orElseThrow();
        assertEquals("med-4", root.getId());
        assertEquals(99.0, root.getPriority(), 1e-9);
    }

    // ==================================================================
    // 2. Insert with Higher Priority & Verify Heapify Up
    // ==================================================================

    @Test
    @DisplayName("2. Insert a medicine with higher priority and verify Heapify Up")
    void test2_insertHigherPriorityAndVerifyHeapifyUp() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        // Fill 2 levels of 4-ary heap (1 root + 4 children + 16 grandchildren = 21 items)
        for (int i = 0; i < 20; i++) {
            h.insert(new MedicineItem("med-" + i, 10.0 + i));
            assertAllInvariants(h);
        }

        // Current max is med-19 with priority 29.0
        assertEquals("med-19", h.peekMax().orElseThrow().getId());
        assertEquals(29.0, h.peekMax().orElseThrow().getPriority());

        // Insert new medicine with higher priority 250.0 at leaf; must sift up to root (index 0)
        h.insert(new MedicineItem("med-emergency", 250.0));
        assertAllInvariants(h);

        assertEquals("med-emergency", h.peekMax().orElseThrow().getId());
        assertEquals(250.0, h.peekMax().orElseThrow().getPriority());
        assertEquals(0, h.indexOfId("med-emergency"));
    }

    // ==================================================================
    // 3. Extract Maximum & Verify Heapify Down
    // ==================================================================

    @Test
    @DisplayName("3. Extract the maximum and verify Heapify Down across 4 children")
    void test3_extractMaximumAndVerifyHeapifyDown() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        double[] scores = {10, 50, 30, 80, 20, 95, 60, 5, 88, 72, 41, 15, 63};
        for (int i = 0; i < scores.length; i++) {
            h.insert(new MedicineItem("med-" + i, scores[i]));
        }

        double prevScore = Double.MAX_VALUE;
        int expectedSize = scores.length;

        while (!h.isEmpty()) {
            MedicineItem max = h.extractMax();
            expectedSize--;
            assertEquals(expectedSize, h.size());
            assertTrue(max.getPriority() <= prevScore,
                    "Extract did not yield descending order: " + max.getPriority() + " > " + prevScore);
            prevScore = max.getPriority();
            assertAllInvariants(h);
            assertFalse(h.contains(max.getId()));
        }
    }

    // ==================================================================
    // 4. Update Priority: Low to High (Heapify Up)
    // ==================================================================

    @Test
    @DisplayName("4. Update a medicine's priority from low to high")
    void test4_updatePriorityLowToHigh() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 15; i++) {
            h.insert(new MedicineItem("med-" + i, 100 - i));
        }

        // med-14 is at a leaf with priority 86.0
        int oldIndex = h.indexOfId("med-14");
        assertTrue(oldIndex > 0);

        // Update med-14 to 999.0
        h.updatePriority("med-14", 999.0);
        assertAllInvariants(h);

        // med-14 must have sifted up to root (index 0)
        assertEquals(0, h.indexOfId("med-14"));
        assertEquals("med-14", h.peekMax().orElseThrow().getId());
        assertEquals(999.0, h.peekMax().orElseThrow().getPriority());
    }

    // ==================================================================
    // 5. Update Priority: High to Low (Heapify Down)
    // ==================================================================

    @Test
    @DisplayName("5. Update a medicine's priority from high to low")
    void test5_updatePriorityHighToLow() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 25; i++) {
            h.insert(new MedicineItem("med-" + i, 200 - i));
        }

        // Root is med-0 with priority 200.0
        assertEquals("med-0", h.peekMax().orElseThrow().getId());
        assertEquals(0, h.indexOfId("med-0"));

        // Demote root med-0 to priority 1.0 (sifts down across 4-ary children)
        h.updatePriority("med-0", 1.0);
        assertAllInvariants(h);

        // New root must be med-1 with priority 199.0
        assertEquals("med-1", h.peekMax().orElseThrow().getId());
        assertEquals(199.0, h.peekMax().orElseThrow().getPriority());
        assertEquals(0, h.indexOfId("med-1"));

        // med-0 must now be located deep down in the heap
        int newIndex = h.indexOfId("med-0");
        assertTrue(newIndex > 0, "med-0 should have sifted down");
        assertEquals(1.0, h.getTask("med-0").orElseThrow().getPriority());
    }

    // ==================================================================
    // 6. Delete Medicine by ID
    // ==================================================================

    @Test
    @DisplayName("6. Delete a medicine by ID (root, internal node, leaf, and last element)")
    void test6_deleteMedicineById() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 20; i++) {
            h.insert(new MedicineItem("med-" + i, (i * 37) % 100));
        }

        // Delete leaf
        MedicineItem deletedLeaf = h.delete("med-19");
        assertEquals("med-19", deletedLeaf.getId());
        assertFalse(h.contains("med-19"));
        assertAllInvariants(h);

        // Delete current root
        MedicineItem rootBefore = h.peekMax().orElseThrow();
        MedicineItem deletedRoot = h.delete(rootBefore.getId());
        assertEquals(rootBefore.getId(), deletedRoot.getId());
        assertFalse(h.contains(rootBefore.getId()));
        assertAllInvariants(h);

        // Delete internal node
        int midIndex = h.size() / 2;
        String midId = h.toList().get(midIndex).getId();
        MedicineItem deletedMid = h.delete(midId);
        assertEquals(midId, deletedMid.getId());
        assertFalse(h.contains(midId));
        assertAllInvariants(h);

        // Attempting to delete non-existent ID throws NoSuchElementException
        assertThrows(NoSuchElementException.class, () -> h.delete("non-existent"));
    }

    // ==================================================================
    // 7. Search for Existing and Non-Existing Medicine
    // ==================================================================

    @Test
    @DisplayName("7. Search for an existing and a non-existing medicine in O(1)")
    void test7_searchExistingAndNonExisting() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        MedicineItem paracetamol = new MedicineItem("MED-PARA", 75.0);
        MedicineItem amoxicillin = new MedicineItem("MED-AMOX", 90.0);

        h.insert(paracetamol);
        h.insert(amoxicillin);

        // Existing lookups
        Optional<MedicineItem> found1 = h.getTask("MED-PARA");
        assertTrue(found1.isPresent());
        assertSame(paracetamol, found1.get());
        assertTrue(h.contains("MED-PARA"));
        assertTrue(h.indexOfId("MED-PARA") >= 0);

        Optional<MedicineItem> found2 = h.getTask("MED-AMOX");
        assertTrue(found2.isPresent());
        assertSame(amoxicillin, found2.get());

        // Non-existing lookups
        Optional<MedicineItem> notFound = h.getTask("MED-UNKNOWN");
        assertTrue(notFound.isEmpty());
        assertFalse(h.contains("MED-UNKNOWN"));
        assertEquals(-1, h.indexOfId("MED-UNKNOWN"));
    }

    // ==================================================================
    // 8. Insert Medicines with Equal Priority Scores (Tie Breaking)
    // ==================================================================

    @Test
    @DisplayName("8. Insert medicines with equal priority scores and verify deterministic tie-breaking")
    void test8_insertEqualPrioritiesTieBreaking() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        // Same priority 50.0, different creation timestamps and IDs
        MedicineItem m1 = new MedicineItem("med-new", 50.0, 3000L);
        MedicineItem m2 = new MedicineItem("med-old", 50.0, 1000L);
        MedicineItem m3 = new MedicineItem("med-alpha", 50.0, 1000L);
        MedicineItem m4 = new MedicineItem("med-beta", 50.0, 2000L);

        h.insert(m1);
        h.insert(m2);
        h.insert(m3);
        h.insert(m4);

        assertAllInvariants(h);

        // Ties broken by: older creation time first (1000L < 2000L < 3000L), then ID alphabetical ("med-alpha" < "med-old")
        assertEquals("med-alpha", h.extractMax().getId());
        assertEquals("med-old", h.extractMax().getId());
        assertEquals("med-beta", h.extractMax().getId());
        assertEquals("med-new", h.extractMax().getId());
    }

    // ==================================================================
    // 9. Delete from One-Element Heap
    // ==================================================================

    @Test
    @DisplayName("9. Delete from a one-element heap")
    void test9_deleteFromOneElementHeap() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        h.insert(new MedicineItem("single-med", 42.0));
        assertEquals(1, h.size());
        assertAllInvariants(h);

        MedicineItem deleted = h.delete("single-med");
        assertEquals("single-med", deleted.getId());
        assertEquals(0, h.size());
        assertTrue(h.isEmpty());
        assertFalse(h.contains("single-med"));
        assertEquals(-1, h.indexOfId("single-med"));
        assertTrue(h.peekMax().isEmpty());
        assertAllInvariants(h);
    }

    // ==================================================================
    // 10. Extract from an Empty Heap
    // ==================================================================

    @Test
    @DisplayName("10. Extract from an empty heap throws NoSuchElementException")
    void test10_extractFromEmptyHeap() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        assertTrue(h.isEmpty());
        assertThrows(NoSuchElementException.class, h::extractMax);

        // Insert and extract back to empty
        h.insert(new MedicineItem("temp", 10.0));
        h.extractMax();
        assertTrue(h.isEmpty());
        assertThrows(NoSuchElementException.class, h::extractMax);
    }

    // ==================================================================
    // 11. Multiple Interleaved Insertions, Updates, and Deletions
    // ==================================================================

    @Test
    @DisplayName("11. Perform multiple insertions, updates, and deletions against a reference oracle")
    void test11_multipleInterleavedOperationsAgainstOracle() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        List<MedicineItem> oracle = new ArrayList<>();
        Random rng = new Random(42);

        Comparator<MedicineItem> oracleCmp = Comparator.<MedicineItem>comparingDouble(MedicineItem::getPriority)
                .thenComparing(Comparator.comparingLong(MedicineItem::getCreatedAtMillis).reversed())
                .thenComparing(Comparator.comparing(MedicineItem::getId).reversed());

        int idCounter = 0;

        for (int step = 0; step < 2000; step++) {
            int op = rng.nextInt(5);

            if (op == 0 || op == 1 || oracle.isEmpty()) {
                // INSERT
                MedicineItem item = new MedicineItem("med-" + idCounter++, rng.nextInt(1000), step);
                h.insert(item);
                oracle.add(item);
            } else if (op == 2) {
                // EXTRACT MAX
                MedicineItem expected = oracle.stream().max(oracleCmp).orElseThrow();
                MedicineItem actual = h.extractMax();
                assertSame(expected, actual);
                oracle.remove(expected);
            } else if (op == 3) {
                // UPDATE PRIORITY
                MedicineItem victim = oracle.get(rng.nextInt(oracle.size()));
                double newP = rng.nextInt(1000);
                h.updatePriority(victim.getId(), newP);
            } else {
                // DELETE BY ID
                MedicineItem victim = oracle.remove(rng.nextInt(oracle.size()));
                MedicineItem deleted = h.delete(victim.getId());
                assertSame(victim, deleted);
            }

            if (step % 50 == 0) {
                assertAllInvariants(h);
                assertEquals(oracle.size(), h.size());
            }
        }

        assertAllInvariants(h);
        assertEquals(oracle.size(), h.size());

        // Drain remaining
        while (!h.isEmpty()) {
            MedicineItem expected = oracle.stream().max(oracleCmp).orElseThrow();
            MedicineItem actual = h.extractMax();
            assertSame(expected, actual);
            oracle.remove(expected);
        }
        assertTrue(oracle.isEmpty());
    }

    // ==================================================================
    // 12. Verify Exact Hash Map Mapping After Every Operation
    // ==================================================================

    @Test
    @DisplayName("12. Verify that every medicine ID maps to its correct heap index after every operation")
    void test12_verifyHashMapSynchronizedAfterEveryOperation() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();

        // Perform 50 operations of various kinds, checking map synchronization after EVERY step
        for (int i = 0; i < 30; i++) {
            h.insert(new MedicineItem("m-" + i, (i * 17) % 67));
            verifyExactIndexPointers(h);
        }

        for (int i = 0; i < 15; i++) {
            h.updatePriority("m-" + i, (i * 31) % 100);
            verifyExactIndexPointers(h);
        }

        for (int i = 0; i < 10; i++) {
            h.extractMax();
            verifyExactIndexPointers(h);
        }

        for (int i = 20; i < 25; i++) {
            if (h.contains("m-" + i)) {
                h.delete("m-" + i);
                verifyExactIndexPointers(h);
            }
        }
    }

    private void verifyExactIndexPointers(IndexedMaxHeap<MedicineItem> h) {
        List<MedicineItem> list = h.toList();
        assertEquals(list.size(), h.size());
        for (int i = 0; i < list.size(); i++) {
            String id = list.get(i).getId();
            assertEquals(i, h.indexOfId(id), "Hash map returned wrong index for " + id);
            assertTrue(h.getTask(id).isPresent());
            assertSame(list.get(i), h.getTask(id).get());
        }
    }

    // ==================================================================
    // 13. Comprehensive 4-Invariant Validation Function Test
    // ==================================================================

    @Test
    @DisplayName("13. Comprehensive 4-invariant validation function passes on valid heap and fails when corrupted")
    void test13_validationFunctionDetectsViolations() {
        IndexedMaxHeap<MedicineItem> h = new IndexedMaxHeap<>();
        for (int i = 0; i < 30; i++) {
            h.insert(new MedicineItem("m-" + i, 100 - i));
        }

        assertTrue(h.validate(), "Valid heap must pass validate()");

        // Corrupt priority of root directly to violate max-heap property
        MedicineItem root = h.peekMax().orElseThrow();
        double originalP = root.getPriority();
        root.setPriority(-100.0);

        assertFalse(h.isValidHeap(), "Corrupted heap must fail isValidHeap()");
        assertFalse(h.validate(), "Corrupted heap must fail validate()");

        // Repair with heapify
        h.heapify(0);
        assertTrue(h.validate(), "Repaired heap must pass validate()");
    }

    @Test
    @DisplayName("14. Large numeric IDs, colliding suffixes, NaN priorities, and heavy delete churn preserve O(1) invariants")
    void test14_boundaryIdsCollisionChurnAndNaN() {
        FourAryMaxHeap<MedicineItem> h = new FourAryMaxHeap<>();

        // Empty and single-element edge cases
        assertTrue(h.isEmpty());
        assertTrue(h.peekMax().isEmpty());
        assertThrows(NoSuchElementException.class, h::extractMax);
        h.insert(new MedicineItem("single", 10.0));
        assertEquals("single", h.extractMax().getId());
        assertTrue(h.isEmpty());

        // Large integer suffix must NOT allocate a multi-GB direct array
        h.insert(new MedicineItem("task-999999999", 80.0));
        assertTrue(h.contains("task-999999999"));
        h.updatePriority("task-999999999", 95.0);
        assertEquals(95.0, h.getTask("task-999999999").orElseThrow().getPriority());
        assertEquals("task-999999999", h.delete("task-999999999").getId());

        // Colliding numeric suffixes ("A-1" and "B-1") must remain distinct via flat table fallback
        h.insert(new MedicineItem("A-1", 30.0));
        h.insert(new MedicineItem("X-0", 40.0));
        h.insert(new MedicineItem("B-1", 50.0));
        assertEquals("A-1", h.delete("A-1").getId());
        assertTrue(h.contains("B-1"));
        h.updatePriority("B-1", 90.0);
        assertEquals("B-1", h.peekMax().orElseThrow().getId());
        h.clear();

        // NaN priorities must be rejected
        assertThrows(IllegalArgumentException.class, () -> h.insert(new MedicineItem("nan", Double.NaN)));
        h.insert(new MedicineItem("ok", 10.0));
        assertThrows(IllegalArgumentException.class, () -> h.updatePriority("ok", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> h.increaseKey("ok", Double.NaN));
        h.clear();

        // Heavy insert/extract churn (10,000 cycles) must rehash tombstones cleanly and stay fast
        for (int i = 0; i < 50; i++) {
            h.insert(new MedicineItem("churn-" + i, i));
        }
        for (int i = 50; i < 10_050; i++) {
            h.extractMax();
            h.insert(new MedicineItem("churn-" + i, i % 500));
        }
        assertEquals(50, h.size());
        assertTrue(h.validate());
    }
}

