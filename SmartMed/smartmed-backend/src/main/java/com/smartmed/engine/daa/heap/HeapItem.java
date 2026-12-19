package com.smartmed.engine.daa.heap;

public interface HeapItem {
    String getId();

    double getPriority();

    void setPriority(double priority);

    long getCreatedAtMillis();
}
