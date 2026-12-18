# SmartMed - architecture

SmartMed is a **modular monolith**: one Spring Boot application containing four independent logical *engines*
plus the REST/WebSocket layer, backed by one MongoDB database, and a React + TypeScript single-page client.

```
 React + TypeScript (Vite, Tailwind, Router, Axios, Recharts)
        |  REST /api/v1 (JSON, JWT)            WebSocket /ws?token=  (live updates)
 ───────┼──────────────────────────────────────────────────────────────────────────
        v
 Spring Boot 3.3 / Java 21
   ┌─────────────────────────────── E4  Web Technologies engine ───────────────────────────────┐
   │ controllers · DTOs · security (JWT, roles) · notifications (outbox) · WebSocket hub         │
   └───────┬───────────────────────────┬───────────────────────────┬────────────────────────────┘
           │ uses                      │ uses                      │ uses
   ┌───────v──────────┐      ┌─────────v──────────┐      ┌─────────v──────────────────────────┐
   │ E1  OS engine    │      │ E2  DAA engine     │      │ E3  Database engine                  │
   │ partitions · SW  │      │ indexed max-heap   │      │ Mongo ledger · event store ·         │
   │ supervisor · UoW │      │ priority formula   │      │ transactions · repositories          │
   │ (framework-free) │      │ (framework-free)   │      │                                      │
   └───────▲──────────┘      └────────────────────┘      └─────────▲────────────────────────────┘
           │  E1 defines ports  StockLedger / EventStore           │ E3 implements them
           └───────────────────────────────────────────────────────┘
                                          MongoDB (replica set)
```

## The four engines

| Engine | Package | Subject | What it really does |
|---|---|---|---|
| **E1** Concurrency & Stock | `engine.os.*` | Operating Systems | Hash-partitioned single writer per medicine, bounded per-partition queues with backpressure, group commit via `UnitOfWork` port, partition supervisor with auto-restart and circuit-breaker halt, durable idempotency, retry head-requeue; fair `ReentrantLock` manager (`MedicineLockManager`) retained as a measured baseline (`LOCK_BASELINE` mode) |
| **E2** Priority Scheduling | `engine.daa.*` | Design & Analysis of Algorithms | **Custom Indexed 4-ary Max Heap** (`FourAryMaxHeap`: dynamic array + direct addressing & flat open-addressing id→index; no `java.util.PriorityQueue` or `HashMap`), 4-ary indexing (`parent = (i-1)/4`, `children = 4i+{1,2,3,4}`), weighted priority formula, thread-safe scheduler with a real operation log |
| **E3** Database | `engine.database.*` | DBMS | MongoDB persistence, idempotent atomic ledger (FEFO), optional multi-document transactions, durable event store, write-ahead allocation journal, indexes, fault injection for the rollback demo |
| **E4** Web | `engine.web.*`, `security`, `config` | Web Technologies | REST controllers, validation, error model, JWT/RBAC, WebSocket, notification outbox with retry, engine monitoring, live demo scenarios |

### Defined interfaces and dependency rules (NFR-07, NFR-08)

* E1 defines three **ports** - `StockLedger` (apply an event idempotently), `EventStore` (durable status + idempotency),
  and `UnitOfWork` (optional transactional boundary for group commits) - and never touches MongoDB or Spring. E3 provides
  the adapters `MongoStockLedger`, `MongoEventStore`, and `MongoUnitOfWork`. Unit tests plug in in-memory implementations,
  so E1 is tested with genuine multi-threading without a database.
* E2 is a leaf module as well: `FourAryMaxHeap` (`IndexedMaxHeap` adapter) → `RestockPriorityScheduler` → used by `RestockService`.
* `ModuleDependencyTest` scans the source tree on every build and fails if E1/E2 import Spring, MongoDB, each other or any
  other SmartMed package, if the heap uses `PriorityQueue`, or if code outside the web layer imports controllers/DTOs.
  (It was mutation-checked: injecting a violation makes it fail.)
* Honest scope of that guarantee: E1 and E2 are strictly independent leaves. The domain packages (`medicine`, `batch`, …)
  and E3's repositories reference each other's types (documents ↔ repositories), as in most Spring Data applications; there
  is no cycle through the engines or the web layer.

## Life of a consumption (FR-04 … FR-10)

```
POST /api/v1/consumption  (Pharmacy Staff, Idempotency-Key)
 │ ConsumptionController → ConsumptionService: validate medicine / department / time
 │ StockEventService.submit(event)
 ▼
E1 StockEngine.submit
 ├─ event.validate()                          malformed events are rejected synchronously (400)
 ├─ supervisor / halt check                   halted partition? reject immediately (503 PARTITION_HALTED)
 ├─ in-flight deduplication                   concurrent duplicate attaches to in-flight future
 ├─ cheap partition capacity check            full? reject with 503 QUEUE_FULL (0 EventStore writes)
 ├─ EventStore.register(event)                atomic insert, _id = eventId → duplicate? answer with stored result
 └─ partitionQueues[p].offer(event)           hash partition p = floorMod(hashCode(medicineId), N)
 ▼
partition worker thread (smartmed-stock-worker-P)  [Single Writer: 1 thread per partition]
 ├─ take 1 event, drain up to K-1 more        group commit batch (default K=16)
 ├─ EventStore.markProcessing                 outside transaction for each event
 ├─ UnitOfWork.inTransaction(...)             one atomic transaction for the whole batch
 │    └─ StockLedger.apply(event)...          (if rollback occurs, replays 1-by-1 in individual transactions)
 ├─ EventStore.markCompleted / finish         terminal status & latency recording outside transaction
 └─ listeners: audit record, inventory evaluation (alerts, restock heap), WebSocket push
```

### Why stock can never go negative or be applied twice

1. **No negative stock** - every batch decrement is one atomic MongoDB update whose filter contains `quantity >= take`.
   If another writer (e.g. a manual batch edit) got there first the update matches nothing and the event fails cleanly.
2. **Mutual exclusion per medicine (Single Writer)** - each medicine maps to partition `p = Math.floorMod(medicineId.hashCode(), N)`.
   In `SINGLE_WRITER` mode, exactly ONE dedicated thread (`smartmed-stock-worker-P`) ever processes events for that partition.
   This guarantees lock-free serialisation and strictly preserves FIFO submission order per medicine without taking any lock.
   `LOCK_BASELINE` mode keeps the previous per-medicine fair `ReentrantLock` mechanism (`MedicineLockManager`) as a measured comparison.
3. **Idempotency, not "exactly-once queues"** - an in-memory queue cannot give exactly-once processing across restarts, and
   SmartMed does not claim it does. Instead: *at-least-once processing* (recovery re-queues unfinished events) combined with
   *idempotent application*:
   * `stock_events._id = eventId` → duplicate submissions are rejected by the database primary key;
   * every batch / medicine document stores the ids of recently applied events (`appliedEventIds`) and each update carries
     `appliedEventIds != eventId` in its filter, so re-applying the same event is a no-op;
   * `consumption_log.eventId` is unique.
   A crash between "stock updated" and "event marked completed" therefore re-runs the event and changes nothing the second
   time (`StockEngineTest.crashBetweenApplyAndStatus`; Mongo-level `EngineAndDatabaseIT`).
4. **All-or-nothing** - with a replica set the whole batch runs in one multi-document transaction via `UnitOfWork.inTransaction`
   (group commit). If one event fails in a batch, the batch transaction rolls back cleanly, and events replay one-by-one in their
   own individual transactions (batch isolation: one bad event never fails the others). Without transactions (`MONGODB_TRANSACTIONS=false`)
   events execute with per-event isolation and write-ahead allocation journaling (`consumption_allocations`).

### Deadlock avoidance and Supervisor

* **Single Writer (no locks):** In `SINGLE_WRITER` mode, worker threads do not take medicine locks on the hot path. Deadlock
  is impossible by design because there are no locks to form a circular wait.
* **Lock Baseline:** In `LOCK_BASELINE` mode, if several medicines ever need to be locked together (`withLocks`), keys are
  acquired in sorted order (global lock ordering) - circular wait is impossible (`MedicineLockManagerTest.orderedMultiLockAvoidsDeadlock`).
* **Supervisor:** Each partition is managed by a supervisor loop that catches `Throwable` (including `Error`), logs it,
  restarts the thread loop if killed, and isolates failures. If a partition fails more than 5 times within 10 seconds, it is marked
  `HALTED`: its remaining queued events fail with `PARTITION_HALTED`, new submits return `QUEUE_FULL` with `PARTITION_HALTED`,
  and other partitions continue serving without interruption.

### Failure recovery (NFR-12)
* Processing failures: transient errors / lock timeouts are retried with exponential back-off; business errors (insufficient
  stock, invalid event) fail immediately and are never retried.
* Database failures: Spring `DataAccessException` / transaction errors are mapped to a retryable `TransientStockException`.
* Restart: `StockEngine.recover()` re-queues events left `QUEUED`/`PROCESSING`; the restock heap is rebuilt from the persisted
  `OPEN` tasks (`RestockService.rebuildHeap`, Floyd O(n)).
* Notification failures: notifications are persisted first (outbox) and delivered afterwards; the dispatcher retries up to 5
  times; listener exceptions are isolated so a failing notification can never stop a stock worker.

## E2 - restock priority (formulas: `priority-scoring.md`)
`InventoryMonitorService` evaluates a medicine after every stock event (coalesced, single background thread): it maintains the
alerts and, when the *effective* stock (usable minus stock expiring within 30 days) is at or below the reorder level, asks
`RestockService.openOrUpdate`, which computes the score and inserts/updates the task in the **indexed 4-ary max-heap**. Approving the
task at the top of the heap is a genuine `extractMax`; other decisions are `delete(id)`. The visualiser page renders the
backend's actual array / tree / operation log.

## Security model
* Stateless JWT (HS256, unique `jti`), BCrypt passwords, logout revokes the token (denylist with TTL index), 5 failed logins
  lock the account for 15 minutes.
* Every endpoint is protected with `@PreAuthorize` (rules centralised in `Roles`); the frontend hides screens but the
  **server decides**. Role matrix: `documentation/api/api-reference.md`.
* Role-based **data** access: Pharmacy Staff only see their own consumption history and no restock/procurement figures;
  Inventory Managers only see stock / restock / procurement audit records.
* CSV exports neutralise spreadsheet-formula injection; list searches quote user input (no regex injection).
* `JwtAuthFilter` is deliberately *not* a Spring bean (a `Filter` bean would also be registered as a global servlet filter
  and its authentication would be wiped by Spring Security's own context filter).

## Design decisions & deviations (please read)
* **Spring Boot 3.3.5 (Java 21)** was chosen instead of the reference project's Boot 4.0.x because the requested stack
  (Spring Data MongoDB, Testcontainers, springdoc) is best supported there; nothing depends on 3.x-only features.
* The reference project (Pharmacy, MIT) uses MariaDB/JPA and Angular. Its **ideas** were reused - FEFO batch selection
  (stock > 0, not expired, earliest expiry first), optimistic locking mapped to HTTP 409, transactional deduction, JWT + role
  security - but the implementation is new and MongoDB-specific. No source file was copied verbatim (see `LICENSES.md`).
* Supplier lead time is stored for information but is **not** an input of the priority formula (requirement).
* MongoDB has no foreign keys: references are validated in the services (medicine type, supplier, medicine, batch ownership).
* Medicine/batch updates use targeted `$set` + version check instead of `save()`, so a concurrent stock update can never be
  overwritten by a stale copy of the document.
* Request records live next to their services; response DTOs live in `engine.web.dto`.
