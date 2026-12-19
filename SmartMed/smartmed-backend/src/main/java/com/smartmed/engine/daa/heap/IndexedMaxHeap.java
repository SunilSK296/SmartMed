package com.smartmed.engine.daa.heap;

/**
 * Legacy Indexed 4-ary Max Heap adapter.
 *
 * @deprecated Superseded by {@link FourAryMaxHeap} featuring Direct Addressing & Flat Open-Addressing.
 *             Retained to ensure 100% backwards compatibility with existing caller interfaces and unit tests.
 * @param <T> Item type extending {@link HeapItem}
 */
@Deprecated(since = "2.0")
public class IndexedMaxHeap<T extends HeapItem> extends FourAryMaxHeap<T> {

    public IndexedMaxHeap() {
        super();
    }

    public IndexedMaxHeap(int initialCapacity) {
        super(initialCapacity);
    }
}
