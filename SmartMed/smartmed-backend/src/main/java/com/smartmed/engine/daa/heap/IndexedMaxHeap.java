package com.smartmed.engine.daa.heap;

@Deprecated(since = "2.0")
public class IndexedMaxHeap<T extends HeapItem> extends FourAryMaxHeap<T> {
    public IndexedMaxHeap() {
        super();
    }

    public IndexedMaxHeap(int initialCapacity) {
        super(initialCapacity);
    }
}
