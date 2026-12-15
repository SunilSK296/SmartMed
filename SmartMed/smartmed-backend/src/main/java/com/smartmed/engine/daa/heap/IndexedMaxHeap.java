package com.smartmed.engine.daa.heap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Custom <b>indexed binary max-heap</b> (no {@code java.util.PriorityQueue} is used).
 *
 * <p>The heap is stored in an array-backed list. A {@link HashMap} maps every item id to its
 * current array index so that an arbitrary item can be located in O(1) average time and then
 * repositioned in O(log n):</p>
 *
 * <pre>
 *  insert          O(log n)      extractMax   O(log n)     peekMax  O(1)
 *  updatePriority  O(log n)      delete       O(log n)     getTask  O(1) average
 *  increaseKey     O(log n)      heapify      O(log n)     rebuildHeap  O(n)  (Floyd)
 * </pre>
 *
 * <p>Ordering: higher priority first; ties are broken by older creation time, then by id so the
 * order is total and deterministic.</p>
 *
 * <p><b>Not thread-safe.</b> Callers (see {@code RestockPriorityScheduler}) must synchronise.</p>
 */
public class IndexedMaxHeap<T extends HeapItem> {

    private final List<T> heap = new ArrayList<>();
    private final Map<String, Integer> index = new HashMap<>();

    private long comparisons;
    private long swaps;
    private long inserts;
    private long extracts;
    private long updates;
    private long deletes;

    // ------------------------------------------------------------------ public operations

    /** Inserts an item. O(log n). @throws IllegalArgumentException if the id already exists. */
    public void insert(T item) {
        if (item == null) {
            throw new IllegalArgumentException("item must not be null");
        }
        if (index.containsKey(item.getId())) {
            throw new IllegalArgumentException("Duplicate heap id: " + item.getId());
        }
        heap.add(item);
        int i = heap.size() - 1;
        index.put(item.getId(), i);
        siftUp(i);
        inserts++;
    }

    /** Removes and returns the highest-priority item. O(log n). @throws NoSuchElementException if empty. */
    public T extractMax() {
        if (heap.isEmpty()) {
            throw new NoSuchElementException("heap is empty");
        }
        T max = heap.get(0);
        removeAt(0);
        extracts++;
        return max;
    }

    /** Returns the highest-priority item without removing it. O(1). */
    public Optional<T> peekMax() {
        return heap.isEmpty() ? Optional.empty() : Optional.of(heap.get(0));
    }

    /**
     * Raises the priority of an item. O(log n).
     *
     * @throws IllegalArgumentException if the new priority is lower than the current one
     * @throws NoSuchElementException   if the id is unknown
     */
    public void increaseKey(String id, double newPriority) {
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

    /** Sets a new priority (increase or decrease) and restores the heap property. O(log n). */
    public void updatePriority(String id, double newPriority) {
        int i = indexOf(id);
        T item = heap.get(i);
        item.setPriority(newPriority);
        // The item can only violate the heap property in one direction; try up, then down.
        int after = siftUp(i);
        if (after == i) {
            siftDown(i);
        }
        updates++;
    }

    /** Removes an arbitrary item by id and returns it. O(log n). */
    public T delete(String id) {
        int i = indexOf(id);
        T item = heap.get(i);
        removeAt(i);
        deletes++;
        return item;
    }

    /** O(1) average lookup by id. */
    public Optional<T> getTask(String id) {
        Integer i = index.get(id);
        return i == null ? Optional.empty() : Optional.of(heap.get(i));
    }

    public boolean contains(String id) {
        return index.containsKey(id);
    }

    /** Restores the heap property for the sub-tree rooted at {@code i} (sift-down). O(log n). */
    public void heapify(int i) {
        if (i < 0 || i >= heap.size()) {
            throw new IndexOutOfBoundsException("index " + i + ", size " + heap.size());
        }
        siftDown(i);
    }

    /**
     * Rebuilds the heap property for the whole array bottom-up (Floyd's algorithm) and re-creates
     * the index map. O(n). Useful after bulk priority recalculation or reconstruction from storage.
     */
    public void rebuildHeap() {
        index.clear();
        for (int i = 0; i < heap.size(); i++) {
            index.put(heap.get(i).getId(), i);
        }
        for (int i = heap.size() / 2 - 1; i >= 0; i--) {
            siftDown(i);
        }
    }

    /** Replaces the content of the heap with {@code items} and builds the heap in O(n). */
    public void rebuildFrom(Collection<? extends T> items) {
        heap.clear();
        index.clear();
        for (T item : items) {
            if (index.containsKey(item.getId())) {
                throw new IllegalArgumentException("Duplicate heap id: " + item.getId());
            }
            index.put(item.getId(), heap.size());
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
        index.clear();
    }

    /** Array representation (level order) - a copy of the backing array. */
    public List<T> toList() {
        return Collections.unmodifiableList(new ArrayList<>(heap));
    }

    /** Index of {@code id} in the backing array, or -1. */
    public int indexOfId(String id) {
        Integer i = index.get(id);
        return i == null ? -1 : i;
    }

    /** Items in descending priority order without modifying this heap (O(n log n)). */
    public List<T> sortedDescending() {
        IndexedMaxHeap<T> copy = new IndexedMaxHeap<>();
        copy.heap.addAll(heap);
        for (int i = 0; i < copy.heap.size(); i++) {
            copy.index.put(copy.heap.get(i).getId(), i);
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

    // ------------------------------------------------------------------ invariants (tests / monitoring)

    /** True if every parent ranks at or above both of its children. */
    public boolean isValidHeap() {
        for (int i = 1; i < heap.size(); i++) {
            if (ranksBelow(heap.get(parent(i)), heap.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** True if the index map is an exact inverse of the backing array. */
    public boolean isIndexConsistent() {
        if (index.size() != heap.size()) {
            return false;
        }
        for (int i = 0; i < heap.size(); i++) {
            Integer mapped = index.get(heap.get(i).getId());
            if (mapped == null || mapped != i) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ internals

    private int indexOf(String id) {
        Integer i = index.get(id);
        if (i == null) {
            throw new NoSuchElementException("Unknown heap id: " + id);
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
        index.remove(removed.getId());
        if (i < heap.size()) {
            // the element moved into slot i may belong above or below it
            int after = siftUp(i);
            if (after == i) {
                siftDown(i);
            }
        }
    }

    /** Moves the element at {@code i} up while it outranks its parent; returns its final index. */
    private int siftUp(int i) {
        while (i > 0) {
            int p = parent(i);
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
            int l = 2 * i + 1;
            int r = l + 1;
            int largest = i;
            if (l < n) {
                comparisons++;
                if (ranksBelow(heap.get(largest), heap.get(l))) {
                    largest = l;
                }
            }
            if (r < n) {
                comparisons++;
                if (ranksBelow(heap.get(largest), heap.get(r))) {
                    largest = r;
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
        if (a == b) {
            return;
        }
        T ta = heap.get(a);
        T tb = heap.get(b);
        heap.set(a, tb);
        heap.set(b, ta);
        index.put(tb.getId(), a);
        index.put(ta.getId(), b);
        swaps++;
    }

    private static int parent(int i) {
        return (i - 1) / 2;
    }

    /**
     * Total order used by the heap: priority, then older creation time, then id.
     * Returns true if {@code a} must be served <i>after</i> {@code b}.
     */
    private boolean ranksBelow(HeapItem a, HeapItem b) {
        int c = Double.compare(a.getPriority(), b.getPriority());
        if (c != 0) {
            return c < 0;
        }
        c = Long.compare(a.getCreatedAtMillis(), b.getCreatedAtMillis());
        if (c != 0) {
            return c > 0; // a is newer -> ranks below
        }
        return a.getId().compareTo(b.getId()) > 0;
    }
}
