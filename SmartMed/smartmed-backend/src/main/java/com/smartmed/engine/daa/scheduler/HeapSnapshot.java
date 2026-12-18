package com.smartmed.engine.daa.scheduler;

import com.smartmed.engine.daa.heap.HeapStats;
import java.util.List;

/** Consistent point-in-time view of the 4-ary indexed max-heap: array order, tree links, validity and statistics. */
public record HeapSnapshot(int size, List<Node> array, RestockTaskNodeView highest, boolean validHeap,
                           boolean indexConsistent, HeapStats stats, List<HeapOperation> operations) {

    /** Node of the array/tree view in the 4-ary heap. parent/child1..4 are array indices or -1. */
    public record Node(int index, int parent, int child1, int child2, int child3, int child4,
                       List<Integer> children, int left, int right, RestockTaskNodeView task) {

        /** Backward-compatible constructor for binary heap callers. */
        public Node(int index, int parent, int left, int right, RestockTaskNodeView task) {
            this(index, parent, left, right, -1, -1,
                    java.util.stream.IntStream.of(left, right).filter(c -> c >= 0).boxed().toList(),
                    left, right, task);
        }
    }

    /** Immutable copy of a task node. */
    public record RestockTaskNodeView(String taskId, String medicineId, String medicineName, double priority,
                                      double computedScore, boolean emergency, Double manualOverride,
                                      String emergencyReason, String emergencyBy, long createdAtMillis,
                                      com.smartmed.engine.daa.priority.PriorityBreakdown breakdown) {
        public static RestockTaskNodeView of(RestockTaskNode n) {
            return new RestockTaskNodeView(n.getId(), n.getMedicineId(), n.getMedicineName(), n.getPriority(),
                    n.getComputedScore(), n.isEmergency(), n.getManualOverride(), n.getEmergencyReason(),
                    n.getEmergencyBy(), n.getCreatedAtMillis(), n.getBreakdown());
        }
    }
}
