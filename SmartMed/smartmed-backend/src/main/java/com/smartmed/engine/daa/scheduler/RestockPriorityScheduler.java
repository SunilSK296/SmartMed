package com.smartmed.engine.daa.scheduler;

import com.smartmed.engine.daa.heap.FourAryMaxHeap;
import com.smartmed.engine.daa.priority.PriorityBreakdown;
import com.smartmed.engine.daa.scheduler.HeapSnapshot.Node;
import com.smartmed.engine.daa.scheduler.HeapSnapshot.RestockTaskNodeView;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe facade over the {@link FourAryMaxHeap}. All mutations take the write lock; snapshots
 * take the read lock, so the visualiser always sees a consistent heap. Every mutation is appended to
 * a bounded operation log which the frontend displays (real operations, not simulated).
 */
public class RestockPriorityScheduler {

    private static final int MAX_LOG = 200;

    private final FourAryMaxHeap<RestockTaskNode> heap = new FourAryMaxHeap<>();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Deque<HeapOperation> log = new ArrayDeque<>();
    private final AtomicLong seq = new AtomicLong();
    private final Clock clock;

    public RestockPriorityScheduler(Clock clock) {
        this.clock = clock;
    }

    public RestockPriorityScheduler() {
        this(Clock.systemUTC());
    }

    /** Inserts a new task. O(log n). */
    public void insert(RestockTaskNode node) {
        lock.writeLock().lock();
        try {
            heap.insert(node);
            record("INSERT", node, null, node.getPriority(), "computed=" + node.getComputedScore());
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Applies a recalculated score (e.g. after a stock change). O(log n). Emergency overrides are kept. */
    public Optional<RestockTaskNodeView> recalculate(String taskId, double newComputed, PriorityBreakdown breakdown) {
        lock.writeLock().lock();
        try {
            Optional<RestockTaskNode> opt = heap.getTask(taskId);
            if (opt.isEmpty()) {
                return Optional.empty();
            }
            RestockTaskNode n = opt.get();
            double before = n.getPriority();
            n.setComputed(newComputed, breakdown);
            double after = n.effective();
            heap.updatePriority(taskId, after);
            record("UPDATE_PRIORITY", n, before, after, "recalculated score=" + newComputed);
            return Optional.of(RestockTaskNodeView.of(n));
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Marks a task as an emergency with a manual priority override; uses increaseKey. O(log n). */
    public Optional<RestockTaskNodeView> markEmergency(String taskId, double overrideScore, String reason, String by) {
        lock.writeLock().lock();
        try {
            Optional<RestockTaskNode> opt = heap.getTask(taskId);
            if (opt.isEmpty()) {
                return Optional.empty();
            }
            RestockTaskNode n = opt.get();
            double before = n.getPriority();
            n.setEmergency(true, overrideScore, reason, by);
            double after = n.effective();
            if (after >= before) {
                heap.increaseKey(taskId, after);
            } else {
                heap.updatePriority(taskId, after);
            }
            record("EMERGENCY_OVERRIDE", n, before, after, "by=" + by + ", reason=" + reason);
            return Optional.of(RestockTaskNodeView.of(n));
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Removes and returns the highest-priority task. O(log n). */
    public Optional<RestockTaskNodeView> extractHighest() {
        lock.writeLock().lock();
        try {
            if (heap.isEmpty()) {
                return Optional.empty();
            }
            RestockTaskNode n = heap.extractMax();
            record("EXTRACT_MAX", n, n.getPriority(), null, "served highest priority");
            return Optional.of(RestockTaskNodeView.of(n));
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Removes a specific task (approved / rejected / fulfilled). O(log n). */
    public Optional<RestockTaskNodeView> remove(String taskId, String reason) {
        lock.writeLock().lock();
        try {
            if (!heap.contains(taskId)) {
                return Optional.empty();
            }
            RestockTaskNode n = heap.delete(taskId);
            record("DELETE", n, n.getPriority(), null, reason);
            return Optional.of(RestockTaskNodeView.of(n));
        } finally {
            lock.writeLock().unlock();
        }
    }

    public Optional<RestockTaskNodeView> peekHighest() {
        lock.readLock().lock();
        try {
            return heap.peekMax().map(RestockTaskNodeView::of);
        } finally {
            lock.readLock().unlock();
        }
    }

    public Optional<RestockTaskNodeView> get(String taskId) {
        lock.readLock().lock();
        try {
            return heap.getTask(taskId).map(RestockTaskNodeView::of);
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean contains(String taskId) {
        lock.readLock().lock();
        try {
            return heap.contains(taskId);
        } finally {
            lock.readLock().unlock();
        }
    }

    public int size() {
        lock.readLock().lock();
        try {
            return heap.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Heap reconstruction from persisted open tasks (start-up recovery), O(n). */
    public void rebuild(Collection<RestockTaskNode> nodes) {
        lock.writeLock().lock();
        try {
            for (RestockTaskNode n : nodes) {
                n.setPriority(n.effective());
            }
            heap.rebuildFrom(nodes);
            record("REBUILD", null, null, null, "rebuilt from " + nodes.size() + " persisted tasks");
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** All tasks ordered by descending priority (does not modify the heap). */
    public List<RestockTaskNodeView> sorted() {
        lock.readLock().lock();
        try {
            return heap.sortedDescending().stream().map(RestockTaskNodeView::of).toList();
        } finally {
            lock.readLock().unlock();
        }
    }

    public HeapSnapshot snapshot() {
        lock.readLock().lock();
        try {
            List<RestockTaskNode> arr = heap.toList();
            int n = arr.size();
            List<Node> nodes = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                int p = i == 0 ? -1 : (i - 1) / 4;
                int c1 = 4 * i + 1;
                int c2 = 4 * i + 2;
                int c3 = 4 * i + 3;
                int c4 = 4 * i + 4;
                List<Integer> children = new ArrayList<>(4);
                if (c1 < n) children.add(c1);
                if (c2 < n) children.add(c2);
                if (c3 < n) children.add(c3);
                if (c4 < n) children.add(c4);
                nodes.add(new Node(i, p, c1 < n ? c1 : -1, c2 < n ? c2 : -1, c3 < n ? c3 : -1, c4 < n ? c4 : -1,
                        children, c1 < n ? c1 : -1, c2 < n ? c2 : -1, RestockTaskNodeView.of(arr.get(i))));
            }
            synchronized (log) {
                return new HeapSnapshot(n, nodes, n == 0 ? null : nodes.get(0).task(), heap.isValidHeap(),
                        heap.isIndexConsistent(), heap.stats(), new ArrayList<>(log));
            }
        } finally {
            lock.readLock().unlock();
        }
    }

    private void record(String type, RestockTaskNode n, Double before, Double after, String detail) {
        HeapOperation op = new HeapOperation(seq.incrementAndGet(), Instant.now(clock), type,
                n == null ? null : n.getId(), n == null ? null : n.getMedicineName(), before, after,
                heap.size(), detail);
        synchronized (log) {
            log.addFirst(op);
            while (log.size() > MAX_LOG) {
                log.removeLast();
            }
        }
    }
}
