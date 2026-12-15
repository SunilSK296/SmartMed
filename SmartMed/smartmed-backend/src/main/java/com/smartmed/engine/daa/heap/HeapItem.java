package com.smartmed.engine.daa.heap;

/**
 * An element that can be stored in the {@link IndexedMaxHeap}.
 *
 * <p>The heap owns the priority of the stored item: {@link #setPriority(double)} is only ever
 * called by the heap while it repositions the element.</p>
 */
public interface HeapItem {

    /** Unique identifier of the item (the key of the heap's index map). */
    String getId();

    /** Current priority. Larger values are served first. */
    double getPriority();

    /** Updates the priority. Called by the heap only. */
    void setPriority(double priority);

    /** Creation time in epoch millis. Used as a tie-breaker (older first). */
    long getCreatedAtMillis();
}
