package com.smartmed.engine.daa.scheduler;

import com.smartmed.engine.daa.heap.HeapStats;
import java.util.List;

/** Consistent point-in-time view of the heap: array order, tree links, validity and statistics. */
public record HeapSnapshot(int size, List<Node> array, RestockTaskNodeView highest, boolean validHeap,
                           boolean indexConsistent, HeapStats stats, List<HeapOperation> operations) {

    /** Node of the array/tree view. parent/left/right are array indices or -1. */
    public record Node(int index, int parent, int left, int right, RestockTaskNodeView task) {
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
