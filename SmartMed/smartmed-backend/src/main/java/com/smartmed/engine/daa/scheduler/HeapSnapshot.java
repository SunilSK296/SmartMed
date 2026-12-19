package com.smartmed.engine.daa.scheduler;

import com.smartmed.engine.daa.heap.HeapStats;
import java.util.List;

public record HeapSnapshot(int size, List<Node> array, RestockTaskNodeView highest, boolean validHeap,
                           boolean indexConsistent, HeapStats stats, List<HeapOperation> operations) {
    public record Node(int index, int parent, int child1, int child2, int child3, int child4,
                       List<Integer> children, int left, int right, RestockTaskNodeView task) {
        public Node(int index, int parent, int left, int right, RestockTaskNodeView task) {
            this(index, parent, left, right, -1, -1,
                    java.util.stream.IntStream.of(left, right).filter(c -> c >= 0).boxed().toList(),
                    left, right, task);
        }
    }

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
