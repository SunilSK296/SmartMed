package com.smartmed.engine.daa.heap;

import java.util.*;

/**
 * High-Performance <b>4-ary Max Heap</b> with <b>Direct Addressing & Flat Open-Addressing</b>.
 *
 * <p>Architectural Evolution (Engine E2):</p>
 * <ul>
 *   <li><b>Removed java.util.HashMap</b>: Completely eliminates pointer-chained Node/Entry object allocations,
 *       hash collisions, and GC pause times during continuous real-time restock recalculations.</li>
 *   <li><b>Flat Open-Addressing Table</b>: Primitive parallel arrays ({@code String[]}, {@code int[]}, {@code byte[]})
 *       with power-of-two bitmasking and linear probing, maximizing CPU L1/L2 spatial cacheline prefetching.</li>
 *   <li><b>Direct Addressing Array</b>: Provides instantaneous O(1) single RAM dereference for integer-addressable IDs.</li>
 *   <li><b>4-ary Branching ($d=4$)</b>: Four 8-byte child pointers fit within a single 64-byte CPU cache line,
 *       slashing tree depth by 50% compared to binary heaps while incurring only 1 memory cache fetch per sift level.</li>
 *   <li><b>Floyd's Linear Bottom-Up Reconstruction ($O(n)$)</b>: Rebuilds large hospital inventory batches in linear time.</li>
 * </ul>
 *
 * @param <T> Item type extending {@link HeapItem}
 */
public class FourAryMaxHeap<T extends HeapItem> {

    public static final int BRANCHING_FACTOR = 4;

    // Slot states for Flat Open-Addressing Table
    private static final byte EMPTY = 0;
    private static final byte OCCUPIED = 1;
    private static final byte DELETED = 2;

    private static final int INITIAL_FLAT_CAPACITY = 256;
    private static final double MAX_LOAD_FACTOR = 0.70;

    // ------------------------------------------------------------------ Core Heap Storage
    protected final List<T> heap = new ArrayList<>();

    // ------------------------------------------------------------------ Flat Open-Addressing Table
    private String[] flatKeys;
    private int[] flatPositions;
    private byte[] flatStates;
    private int flatCapacity;
    private int flatMask;
    private int flatSize = 0;
    private int flatTombstones = 0;

    // ------------------------------------------------------------------ Direct Addressing Array
    private int[] directTable;
    private static final int INITIAL_DIRECT_CAPACITY = 4096;
    private static final int MAX_DIRECT_CAPACITY = 65_536;

    // Performance & operational counters
    protected long comparisons;
    protected long swaps;
    protected long inserts;
    protected long extracts;
    protected long updates;
    protected long deletes;

    public FourAryMaxHeap(int initialCapacity) {
        initFlatTable(initialCapacity);
        this.directTable = new int[INITIAL_DIRECT_CAPACITY];
        Arrays.fill(this.directTable, -1);
    }

    public FourAryMaxHeap() {
        this(INITIAL_FLAT_CAPACITY);
    }

    // ------------------------------------------------------------------ Flat & Direct Table Internals

    private void initFlatTable(int cap) {
        this.flatCapacity = nextPowerOfTwo(Math.max(16, cap));
        this.flatMask = flatCapacity - 1;
        this.flatKeys = new String[flatCapacity];
        this.flatPositions = new int[flatCapacity];
        this.flatStates = new byte[flatCapacity];
        this.flatSize = 0;
        this.flatTombstones = 0;
    }

    private static int nextPowerOfTwo(int val) {
        int cap = 1;
        while (cap < val) {
            cap <<= 1;
        }
        return cap;
    }

    private int hash(String key) {
        int h = key.hashCode();
        return (h ^ (h >>> 16)) & 0x7fffffff;
    }

    private void flatPut(String key, int heapIndex) {
        if ((double) (flatSize + flatTombstones + 1) / flatCapacity >= MAX_LOAD_FACTOR) {
            int nextCap = ((double) (flatSize + 1) / flatCapacity >= MAX_LOAD_FACTOR * 0.75)
                    ? flatCapacity * 2
                    : flatCapacity;
            rehashFlatTable(nextCap);
        }

        int h = hash(key);
        int firstDeleted = -1;

        for (int i = 0; i < flatCapacity; i++) {
            int slot = (h + i) & flatMask;
            byte st = flatStates[slot];

            if (st == OCCUPIED) {
                if (flatKeys[slot].equals(key)) {
                    flatPositions[slot] = heapIndex;
                    return;
                }
            } else if (st == DELETED) {
                if (firstDeleted == -1) {
                    firstDeleted = slot;
                }
            } else { // EMPTY
                int target = (firstDeleted != -1) ? firstDeleted : slot;
                if (flatStates[target] == DELETED) {
                    flatTombstones--;
                }
                flatKeys[target] = key;
                flatPositions[target] = heapIndex;
                flatStates[target] = OCCUPIED;
                flatSize++;
                return;
            }
        }

        if (firstDeleted != -1) {
            flatTombstones--;
            flatKeys[firstDeleted] = key;
            flatPositions[firstDeleted] = heapIndex;
            flatStates[firstDeleted] = OCCUPIED;
            flatSize++;
        } else {
            rehashFlatTable(flatCapacity * 2);
            flatPut(key, heapIndex);
        }
    }

    private int flatGet(String key) {
        if (key == null || flatSize == 0) return -1;
        int h = hash(key);

        for (int i = 0; i < flatCapacity; i++) {
            int slot = (h + i) & flatMask;
            byte st = flatStates[slot];

            if (st == OCCUPIED) {
                if (flatKeys[slot].equals(key)) {
                    return flatPositions[slot];
                }
            } else if (st == EMPTY) {
                return -1;
            }
        }
        return -1;
    }

    private boolean flatRemove(String key) {
        if (key == null || flatSize == 0) return false;
        int h = hash(key);

        for (int i = 0; i < flatCapacity; i++) {
            int slot = (h + i) & flatMask;
            byte st = flatStates[slot];

            if (st == OCCUPIED) {
                if (flatKeys[slot].equals(key)) {
                    flatStates[slot] = DELETED;
                    flatKeys[slot] = null;
                    flatSize--;
                    flatTombstones++;
                    return true;
                }
            } else if (st == EMPTY) {
                return false;
            }
        }
        return false;
    }

    private void flatUpdatePosition(String key, int newHeapIndex) {
        if (key == null) return;
        int h = hash(key);

        for (int i = 0; i < flatCapacity; i++) {
            int slot = (h + i) & flatMask;
            byte st = flatStates[slot];

            if (st == OCCUPIED) {
                if (flatKeys[slot].equals(key)) {
                    flatPositions[slot] = newHeapIndex;
                    return;
                }
            } else if (st == EMPTY) {
                break;
            }
        }
        // Fallback: put if not yet present
        flatPut(key, newHeapIndex);
    }

    private void rehashFlatTable(int newCapacity) {
        String[] oldKeys = flatKeys;
        int[] oldPositions = flatPositions;
        byte[] oldStates = flatStates;
        int oldCap = flatCapacity;

        initFlatTable(newCapacity);

        for (int i = 0; i < oldCap; i++) {
            if (oldStates[i] == OCCUPIED) {
                flatPut(oldKeys[i], oldPositions[i]);
            }
        }
    }

    // Direct Addressing Array helpers
    private int extractIntId(String id) {
        if (id == null) return -1;
        int lastDash = id.lastIndexOf('-');
        if (lastDash >= 0 && lastDash < id.length() - 1) {
            try {
                return Integer.parseInt(id.substring(lastDash + 1));
            } catch (NumberFormatException ignored) {}
        }
        try {
            return Integer.parseInt(id);
        } catch (NumberFormatException ignored) {}
        return -1;
    }

    private void ensureDirectCapacity(int intId) {
        if (intId >= directTable.length && intId < MAX_DIRECT_CAPACITY) {
            int newCap = Math.min(MAX_DIRECT_CAPACITY, Math.max(directTable.length * 2, intId + 1024));
            int[] newArr = new int[newCap];
            Arrays.fill(newArr, -1);
            System.arraycopy(directTable, 0, newArr, 0, directTable.length);
            directTable = newArr;
        }
    }

    private void directPut(int intId, int heapIndex) {
        if (intId >= 0 && intId < MAX_DIRECT_CAPACITY) {
            ensureDirectCapacity(intId);
            directTable[intId] = heapIndex;
        }
    }

    private void directRemove(int intId, int removedIndex) {
        if (intId >= 0 && intId < directTable.length && directTable[intId] == removedIndex) {
            directTable[intId] = -1;
        }
    }

    // ------------------------------------------------------------------ 4-Ary Index Formulas

    public static int parentOf(int i) {
        return i <= 0 ? -1 : (i - 1) / BRANCHING_FACTOR;
    }

    public static int child1Of(int i) {
        return BRANCHING_FACTOR * i + 1;
    }

    public static int child2Of(int i) {
        return BRANCHING_FACTOR * i + 2;
    }

    public static int child3Of(int i) {
        return BRANCHING_FACTOR * i + 3;
    }

    public static int child4Of(int i) {
        return BRANCHING_FACTOR * i + 4;
    }

    public static int[] childrenOf(int i) {
        return new int[]{
                BRANCHING_FACTOR * i + 1,
                BRANCHING_FACTOR * i + 2,
                BRANCHING_FACTOR * i + 3,
                BRANCHING_FACTOR * i + 4
        };
    }

    // ------------------------------------------------------------------ Public Heap Operations

    /**
     * Inserts an item into the 4-ary Max Heap. O(log4 n).
     * Synchronizes position in the Flat Open-Addressing Table and Direct Table.
     */
    public void insert(T item) {
        if (item == null) {
            throw new IllegalArgumentException("Item must not be null");
        }
        if (Double.isNaN(item.getPriority())) {
            throw new IllegalArgumentException("Item priority must not be NaN");
        }
        if (contains(item.getId())) {
            throw new IllegalArgumentException("Duplicate heap ID: " + item.getId());
        }

        heap.add(item);
        int i = heap.size() - 1;
        flatPut(item.getId(), i);

        int intId = extractIntId(item.getId());
        if (intId >= 0) {
            directPut(intId, i);
        }

        siftUp(i);
        inserts++;
    }

    /**
     * Removes and returns the highest priority element at root (index 0). O(4 log4 n).
     */
    public T extractMax() {
        if (heap.isEmpty()) {
            throw new NoSuchElementException("Heap is empty; cannot extract maximum");
        }
        T max = heap.get(0);
        removeAt(0);
        extracts++;
        return max;
    }

    /**
     * Returns the highest priority item without removing it. O(1).
     */
    public Optional<T> peekMax() {
        return heap.isEmpty() ? Optional.empty() : Optional.of(heap.get(0));
    }

    /**
     * Updates the priority score of an item by String ID and repositions it. O(log4 n).
     */
    public void updatePriority(String id, double newPriority) {
        if (Double.isNaN(newPriority)) {
            throw new IllegalArgumentException("Priority must not be NaN");
        }
        int i = indexOf(id);
        T item = heap.get(i);
        item.setPriority(newPriority);

        int after = siftUp(i);
        if (after == i) {
            siftDown(i);
        }
        updates++;
    }

    /**
     * Direct integer ID priority update. Instant O(1) table lookup + O(log4 n) repositioning.
     */
    public void updatePriority(int intId, double newPriority) {
        if (Double.isNaN(newPriority)) {
            throw new IllegalArgumentException("Priority must not be NaN");
        }
        int i = getByIntId(intId);
        if (i < 0) {
            throw new NoSuchElementException("Unknown integer ID: " + intId);
        }
        T item = heap.get(i);
        item.setPriority(newPriority);

        int after = siftUp(i);
        if (after == i) {
            siftDown(i);
        }
        updates++;
    }

    /**
     * Increases key priority (siftUp only). O(log4 n).
     */
    public void increaseKey(String id, double newPriority) {
        if (Double.isNaN(newPriority)) {
            throw new IllegalArgumentException("Priority must not be NaN");
        }
        int i = indexOf(id);
        T item = heap.get(i);
        if (newPriority < item.getPriority()) {
            throw new IllegalArgumentException("increaseKey requires newPriority >= current ("
                    + newPriority + " < " + item.getPriority() + ")");
        }
        item.setPriority(newPriority);
        siftUp(i);
        updates++;
    }

    /**
     * Deletes an item by ID and returns it. O(log4 n).
     */
    public T delete(String id) {
        int i = indexOf(id);
        T item = heap.get(i);
        removeAt(i);
        deletes++;
        return item;
    }

    /**
     * Deletes an item by ID (alias for delete). O(log4 n).
     */
    public T deleteById(String id) {
        return delete(id);
    }

    /**
     * O(1) lookup by ID using Direct Addressing (fast path) or Flat Open-Addressing Table (fallback).
     */
    public Optional<T> getTask(String id) {
        int i = indexOfId(id);
        return i < 0 ? Optional.empty() : Optional.of(heap.get(i));
    }

    /**
     * Find by ID (alias for getTask).
     */
    public Optional<T> findById(String id) {
        return getTask(id);
    }

    /**
     * Instantaneous O(1) lookup via Direct Addressing Array.
     */
    public int getByIntId(int intId) {
        if (intId >= 0 && intId < directTable.length) {
            int idx = directTable[intId];
            if (idx >= 0 && idx < heap.size()) {
                return idx;
            }
        }
        return -1;
    }

    public boolean contains(String id) {
        return indexOfId(id) >= 0;
    }

    public int indexOfId(String id) {
        if (id == null) return -1;
        int intId = extractIntId(id);
        if (intId >= 0 && intId < directTable.length) {
            int idx = directTable[intId];
            if (idx >= 0 && idx < heap.size() && heap.get(idx).getId().equals(id)) {
                return idx;
            }
        }
        return flatGet(id);
    }

    public void heapify(int i) {
        if (i < 0 || i >= heap.size()) {
            throw new IndexOutOfBoundsException("index " + i + ", size " + heap.size());
        }
        siftDown(i);
    }

    /**
     * Rebuilds the 4-ary heap in linear O(n) time using Floyd's bottom-up algorithm.
     */
    public void rebuildHeap() {
        initFlatTable(Math.max(INITIAL_FLAT_CAPACITY, heap.size() * 2));
        Arrays.fill(directTable, -1);

        for (int i = 0; i < heap.size(); i++) {
            String id = heap.get(i).getId();
            flatPut(id, i);
            int intId = extractIntId(id);
            if (intId >= 0) {
                directPut(intId, i);
            }
        }

        if (heap.size() <= 1) {
            return;
        }

        for (int i = parentOf(heap.size() - 1); i >= 0; i--) {
            siftDown(i);
        }
    }

    /**
     * Replaces content with {@code items} and builds 4-ary heap in linear O(n) time.
     */
    public void rebuildFrom(Collection<? extends T> items) {
        heap.clear();
        initFlatTable(Math.max(INITIAL_FLAT_CAPACITY, items.size() * 2));
        Arrays.fill(directTable, -1);

        for (T item : items) {
            if (contains(item.getId())) {
                throw new IllegalArgumentException("Duplicate heap ID: " + item.getId());
            }
            int idx = heap.size();
            flatPut(item.getId(), idx);
            int intId = extractIntId(item.getId());
            if (intId >= 0) {
                directPut(intId, idx);
            }
            heap.add(item);
        }
        rebuildHeap();
    }

    public int size() {
        return heap.size();
    }

    public boolean isEmpty() {
        return heap.isEmpty();
    }

    public void clear() {
        heap.clear();
        initFlatTable(INITIAL_FLAT_CAPACITY);
        Arrays.fill(directTable, -1);
    }

    public List<T> toList() {
        return Collections.unmodifiableList(new ArrayList<>(heap));
    }

    public List<T> sortedDescending() {
        FourAryMaxHeap<T> copy = new FourAryMaxHeap<>(heap.size() * 2);
        for (T it : heap) {
            copy.heap.add(it);
        }
        for (int i = 0; i < copy.heap.size(); i++) {
            copy.flatPut(copy.heap.get(i).getId(), i);
        }
        List<T> out = new ArrayList<>(heap.size());
        while (!copy.isEmpty()) {
            out.add(copy.extractMax());
        }
        return out;
    }

    public HeapStats stats() {
        return new HeapStats(comparisons, swaps, inserts, extracts, updates, deletes);
    }

    public HeapStats getStats() {
        return stats();
    }

    // ------------------------------------------------------------------ Validation & Invariants

    public boolean isValidHeap() {
        for (int i = 1; i < heap.size(); i++) {
            if (ranksBelow(heap.get(parentOf(i)), heap.get(i))) {
                return false;
            }
        }
        return true;
    }

    public boolean isIndexConsistent() {
        if (flatSize != heap.size()) {
            return false;
        }
        for (int i = 0; i < heap.size(); i++) {
            int mapped = flatGet(heap.get(i).getId());
            if (mapped != i) {
                return false;
            }
        }
        return true;
    }

    public boolean validate() {
        if (!isValidHeap()) return false;
        if (!isIndexConsistent()) return false;
        Set<String> seen = new HashSet<>();
        for (T item : heap) {
            if (!seen.add(item.getId())) return false;
        }
        return true;
    }

    public boolean validateHeap() {
        return validate();
    }

    // ------------------------------------------------------------------ Internal Heap Mechanics

    private int indexOf(String id) {
        int i = indexOfId(id);
        if (i < 0) {
            throw new NoSuchElementException("Unknown heap ID: " + id);
        }
        return i;
    }

    private void removeAt(int i) {
        int last = heap.size() - 1;
        T removed = heap.get(i);

        if (i != last) {
            swap(i, last);
        }
        heap.remove(last);
        flatRemove(removed.getId());
        int intId = extractIntId(removed.getId());
        if (intId >= 0) {
            directRemove(intId, last);
        }

        if (i < heap.size()) {
            int after = siftUp(i);
            if (after == i) {
                siftDown(i);
            }
        }
    }

    private int siftUp(int i) {
        while (i > 0) {
            int p = parentOf(i);
            comparisons++;
            if (ranksBelow(heap.get(p), heap.get(i))) {
                swap(p, i);
                i = p;
            } else {
                break;
            }
        }
        return i;
    }

    private void siftDown(int i) {
        int n = heap.size();
        while (true) {
            int largest = i;
            int firstChild = BRANCHING_FACTOR * i + 1;
            int lastChild = Math.min(n, BRANCHING_FACTOR * i + 5);

            for (int c = firstChild; c < lastChild; c++) {
                comparisons++;
                if (ranksBelow(heap.get(largest), heap.get(c))) {
                    largest = c;
                }
            }

            if (largest == i) {
                return;
            }

            swap(i, largest);
            i = largest;
        }
    }

    private void swap(int a, int b) {
        if (a == b) return;
        T ta = heap.get(a);
        T tb = heap.get(b);
        heap.set(a, tb);
        heap.set(b, ta);

        flatUpdatePosition(tb.getId(), a);
        flatUpdatePosition(ta.getId(), b);

        int idA = extractIntId(ta.getId());
        if (idA >= 0) directPut(idA, b);

        int idB = extractIntId(tb.getId());
        if (idB >= 0) directPut(idB, a);

        swaps++;
    }

    private boolean ranksBelow(HeapItem a, HeapItem b) {
        int c = Double.compare(a.getPriority(), b.getPriority());
        if (c != 0) {
            return c < 0; // a has lower priority -> ranks below
        }
        c = Long.compare(a.getCreatedAtMillis(), b.getCreatedAtMillis());
        if (c != 0) {
            return c > 0; // a is newer -> ranks below older b
        }
        return a.getId().compareTo(b.getId()) > 0;
    }
}
