# Test report

> Generated from the actual runs described below. Nothing in this file is an invented or "expected" result.
> Anything that could **not** be executed in the environment where the project was built is listed explicitly in section 3.

## 1. Environment of this run
* Ubuntu 24.04 sandbox, OpenJDK 21, Node 22, JUnit 5 (console launcher), Mockito, JaCoCo 0.8.11.
* **No Maven Central access, no Docker, no MongoDB** in that sandbox. The Java sources were therefore compiled against the
  Spring 7 jars bundled in the uploaded reference build plus **hand-written API stubs** for Spring Data MongoDB, the Mongo
  driver and Spring WebSocket. This proves the code is internally consistent and type-correct; it does **not** prove it works
  against the real libraries (version differences, runtime wiring). See section 3.

## 2. Executed and passing

### Backend - 138 JUnit 5 tests, 0 failed, 0 skipped
| Test class | Passed | Failed | Skipped | Seconds |
|---|---|---|---|---|
| `AuthServiceTest` | 6 | 0 | 0 | 0.70 |
| `ConsumptionServiceTest` | 4 | 0 | 0 | 0.11 |
| `ControllerSecurityCoverageTest` | 1 | 0 | 0 | 0.02 |
| `Indexed4AryMaxHeapTest` | 14 | 0 | 0 | 0.06 |
| `IndexedMaxHeapTest` | 15 | 0 | 0 | 0.06 |
| `JwtServiceTest` | 5 | 0 | 0 | 0.45 |
| `LoginAttemptTrackerTest` | 1 | 0 | 0 | 0.01 |
| `MedicineLockManagerTest` | 5 | 0 | 0 | 0.13 |
| `ModuleDependencyTest` | 5 | 0 | 0 | 0.06 |
| `PriorityCalculatorTest` | 8 | 0 | 0 | 0.00 |
| `PriorityInputsFactoryTest` | 1 | 0 | 0 | 0.00 |
| `ReportWritersTest` | 4 | 0 | 0 | 0.05 |
| `RestockPrioritySchedulerTest` | 7 | 0 | 0 | 0.03 |
| `RestockServiceTest` | 10 | 0 | 0 | 0.20 |
| `StockEngineBaselineTest` | 17 | 0 | 0 | 3.98 |
| `StockEngineConcurrencyTest` | 10 | 0 | 0 | 2.54 |
| `StockEngineLoadTest` | 2 | 0 | 0 | 13.67 |
| `StockEngineTest` | 17 | 0 | 0 | 3.94 |
| `StockEventQueueTest` | 4 | 0 | 0 | 0.03 |
| `StockEventServiceTest` | 2 | 0 | 0 | 0.00 |

What these cover:
* **E1 OS** - queue insertion, worker processing, per-medicine locking, mutual exclusion under 16 threads, lock timeout and
  release-on-exception, deadlock avoidance (opposite lock order, 4,000 iterations), the **100-unit Paracetamol demo
  (30 + 40 + 50 simultaneously)**, 300 simultaneous events with exact stock conservation, same-medicine contention, duplicate
  flood (50 simultaneous submissions of one id → applied once), idempotent replay, FEFO across batches and expired-stock
  exclusion, receipts/adjustments/write-offs, retry with back-off, bounded retries, crash between "applied" and "completed"
  (no double deduction), start-up recovery, listener isolation, queue-full back-pressure, metrics.
* **E2 DAA** - insert / extractMax / peekMax / increaseKey / updatePriority (both directions) / delete / getTask / heapify /
  rebuildHeap / rebuildFrom, tie-breaking, index-map consistency, a 5,000-step randomised test against a sorted-list oracle,
  complexity sanity, priority formulas and weights, the documented worked example, scheduler snapshot / operation log /
  emergency override / concurrent mutation (8 threads) / rebuild.
* **Restock life-cycle (real heap + calculator, faked repositories)** - task creation, re-prioritisation, expiry raising
  priority, emergency override (reason + user), approve = extractMax, non-top decision = delete, final decisions, rejection
  cool-down, heap rebuild after restart, auto-cancel when stock recovers.
* **Web / security** - JWT issue/parse/tamper/expiry/foreign key/weak secret, login success and generic errors, lock-out after
  5 failures, token revocation on logout, consumption request validation and error mapping (404/422/400), engine-error → HTTP
  status mapping, priority-input factory (usable / expiring / expired stock), CSV injection and escaping, PDF structure.
* **Architecture guards** - E1/E2 framework-free and independent, heap does not use `PriorityQueue`, web layer is the top
  layer, **every controller endpoint declares `@PreAuthorize`** (all three guards were mutation-checked).
* **Load (engine level)** - 10,000 mixed events (+400 duplicate resubmissions), 64 client threads, 16 workers:
  ```
  SmartMed engine load test (in-memory ledger)
  events submitted        : 10000 (+400 duplicate resubmissions)
  workers / clients       : 16 / 64
  wall-clock              : 542 ms  (18450 events/s)
  success rate            : 100.00 %   (target >= 99.5 %)
  completed / failed      : 10000 / 0
  duplicates rejected     : 400
  avg / p95 / max latency : 280.2 / 481.0 / 489 ms  (target avg < 1000 ms)
  lock contentions        : 2430 of 10000 acquisitions
  stock conservation      : verified for 50 medicines, no negative stock
  ```
  (in-memory ledger: this measures the concurrency engine, not MongoDB).

Stability: the concurrency tests were repeated 15 + 20 times during development. One flaky assertion (it required the scheduler to
overlap two threads) was found and fixed by moving the contention check into a deterministic test.

### Coverage (JaCoCo line coverage of the executed unit tests - `results/backend-coverage-unit-tests.txt`)
| Area | Line coverage |
|---|---|
| E1 OS - events / queue / synchronization / worker | 90.9 % / 84.6 % / 92.5 % / 89.1 % |
| E2 DAA - heap / priority / scheduler | 98.0 % / 97.0 % / 93.0 % |
| auth, restock, consumption (service logic) | 97.9 %, 75.1 %, 73.2 % |
| reports (CSV/PDF writers + service) | 52.2 % (writers fully covered; report queries need MongoDB) |
| **E3 database services (Mongo ledger, event store)** | **0 % - needs the integration tests, not run here** |
| web controllers | 0 % - needs the integration tests, not run here |
| all main code | 33.2 % |

**NFR-11 (≥ 80 % coverage of critical business logic)** is met for the two algorithmic engines (E1, E2) - the parts that can
run without a database - and is **not demonstrated** for the MongoDB ledger / controllers until `mvn verify` is run with Docker.
`pom.xml` enforces ≥ 80 % line coverage on `engine.os.*` and `engine.daa.*` in `mvn verify`.

### Frontend
* `tsc -b` (strict, no unused locals/params) - 0 errors; `vite build` - 726 modules, route-level code splitting.
* Vitest - **6 passed** (heap tree layout maths, formatting helpers).
* The UI was **not** exercised in a browser against the running backend in the build environment.

### Load-test scripts
`load-tests/*.mjs` were run only against a **mock** HTTP server to verify the scripts' own logic (counting, percentiles, exit
codes). Those numbers are meaningless for the real system and are not reported. Run them against the real stack (see
`load-tests/README.md`).

## 3. Written but NOT executed in the build environment (you must run these)
| What | Why not run | How to run |
|---|---|---|
| `SecurityAndValidationIT` (login, RBAC matrix, role-based data, validation, 404/409 formats, logout revocation) | needs Docker (Testcontainers MongoDB replica set) and Maven Central | `cd smartmed-backend; .\mvnw.cmd verify` |
| `EngineAndDatabaseIT` (Paracetamol 30/40/50 on MongoDB, 300 simultaneous events, FEFO, **transaction rollback**, unique indexes, optimistic locking, audit) | same | same |
| `EndToEndWorkflowIT` (consumption → alert → restock task → approval → PO → receipt → stock restored; reports/CSV/PDF; seeded data checks) | same | same |
| Full application start-up with the real Spring Boot 3.3 / Spring Data MongoDB 4.3 libraries | no dependency resolution | `.\mvnw.cmd spring-boot:run` |
| HTTP load test, 10,000-record latency test, 8-hour availability test | need the running system | `load-tests/README.md` |
| Browser check of the 20 screens, tablet layout | no browser | `npm run dev` |
| Windows 11 execution of the scripts (`mvnw.cmd`, `start-mongo-replset.ps1`) | Ubuntu sandbox only | README |

Skipped tests: none were skipped; the integration tests are *excluded from the sandbox run*, and on a machine without Docker
they skip themselves (`@Testcontainers(disabledWithoutDocker = true)`) and are reported as skipped by Maven.

## 4. Verified Full-Stack Execution (Windows 11 + Docker Desktop)

Executed after engineering review and refactoring across all four engines:

* **Backend unit & engine-load tests (`mvn verify` surefire):** **151 tests run, 0 failures, 0 errors, 0 skipped** (including `ExcelSheetParserTest` 7, `ConsumptionServiceTest` 6, `Indexed4AryMaxHeapTest` 15, `IndexedMaxHeapTest` 15, `RestockPrioritySchedulerTest` 8, `StockEngineConcurrencyTest` 12, `StockEngineTest` 17, `StockEngineBaselineTest` 17, `StockEngineLoadTest` 2, plus auth/JWT/restock/reports/architecture tests).
* **Backend integration tests (`mvn verify` failsafe with Testcontainers `mongo:7.0` replica set):** **19 tests run, 0 failures, 0 errors, 0 skipped**:
  * `EndToEndWorkflowIT`: 4/4 passed
  * `EngineAndDatabaseIT`: 8/8 passed (including real MongoDB replica-set transaction rollback)
  * `SecurityAndValidationIT`: 7/7 passed
* **Coverage gate (`jacoco:check`):** ≥ 80% line coverage requirement met on `com.smartmed.engine.os.*` and `com.smartmed.engine.daa.*`.
* **Frontend (`smartmed-frontend`):** `npx tsc -b` (0 errors), `vitest run` (6/6 passed), `vite build` (production bundle built cleanly).
* **Docker Compose stack (`docker compose --profile app up -d --build`):**
  * `smartmed-mongo` (`mongo:7.0` replica set `rs0`), `smartmed-backend` (Spring Boot on `:8081`), `smartmed-frontend` (Nginx SPA + `/api` & `/ws` proxy on `:8082`) all healthy/running.
  * `/actuator/health` returned `{"status":"UP"}`; `/api/v1/engines/status` reported `E1=UP`, `E2=UP`, `E3=UP`, `E4=UP`.
  * All 6 live E1 demo scenarios (`concurrent`, `duplicate`, `insufficient`, `fefo`, `rollback`, `notification-retry`) returned `passed: true`.
  * E2 heap endpoints (`/api/v1/engines/daa/heap`, `/recalculate`, `/rebuild`, `/tasks`) returned `validHeap: true`, `indexConsistent: true`.
  * WebSocket handshake (`ws://localhost:8082/ws?token=...`) and PDF export (`/api/v1/reports/stock?format=pdf`) verified `200 OK`.
  * Live HTTP load run (`node load-tests/http-load.mjs --events 1000 --concurrency 100 --base http://localhost:8082/api/v1`): 1000/1000 `201` responses (100.00% success), exact stock conservation (1000/1000), 20/20 duplicate keys rejected, 0 lock contentions. Because `http-load.mjs` targets a single medicine (single partition worker writing serially to MongoDB transactions), observed average HTTP latency at 100 concurrency was `1637.2 ms` (above the `< 1000 ms` NFR-01 single-request target; multi-medicine workloads shard across 8 partitions).
* **Not executed in this run:** 8-hour soak test (`load-tests/soak.mjs`), 10,000-record `bulk-data.js` latency run (`load-tests/api-latency.mjs`), and interactive visual browser QA / accessibility audit.

## 5. Historical notes from initial build environment
1. First `mvn verify` / `spring-boot:run` may reveal API-version differences my stubs could not (most likely places:
   `Update.fromDocument`, `MongoTemplate.insert(Collection, Class)`, Spring Data query-derivation names).
2. Mongo transactions need the replica set (the Docker Compose file starts one); otherwise set `MONGODB_TRANSACTIONS=false`.
3. Dates: `LocalDate` is stored by Spring Data as start-of-day in the JVM's time zone; raw filters use the same conversion
   (`Pages.date`). Run backend and `bulk-data.js` in the same time zone.
