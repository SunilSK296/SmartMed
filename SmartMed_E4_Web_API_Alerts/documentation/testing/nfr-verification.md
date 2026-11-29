# Non-functional requirements - how each one is implemented and verified

The NFR numbers are **targets**. This table says where the target is implemented, how it is measured, and what has **actually
been demonstrated so far** (see `test-report.md`). "Measured here" = executed in the build sandbox (engine-level, in-memory
ledger); "You run" = needs the real stack, a script/test is provided but no result exists yet.

| NFR | Target | Implementation | Verification | Status |
|---|---|---|---|---|
| 01 | avg stock-update latency < 1 s | hash-partitioned single writer, group commit, locks (baseline), atomic Mongo updates | `StockEngineLoadTest` (engine), `load-tests/http-load.mjs` (HTTP + Mongo), live `engines/os/metrics` | Measured here: avg < 50 ms for a 10,000-event burst (in-memory). **You run** for MongoDB |
| 02 | ≥ 100 simultaneous events | queue capacity 10,000, 8 workers (configurable) | `StockEngineTest.manySimultaneousEvents` (300), IT, http-load (`--concurrency 100`) | Measured here (engine). **You run** (Mongo) |
| 03 | zero lost / duplicated updates | idempotent ledger, event store, single-writer partitions, locks | conservation asserted in `StockEngineTest`, `StockEngineLoadTest`, `EngineAndDatabaseIT`, http-load | Measured here (50 medicines × 10,000 events, exact). **You run** (Mongo) |
| 04 | zero negative stock | conditional atomic updates + single-writer partitions / locks | same tests; `invariant stock ≥ 0` asserted | Measured here. **You run** (Mongo) |
| 05 | easy-to-use dashboard | role-specific dashboard, search, filters, confirmations, toasts, empty/loading/error states | review | Built; **no usability study** |
| 06 | desktop & tablet responsive | Tailwind responsive grid, collapsible sidebar (<1024 px), horizontally scrollable tables | review | Built; **not checked in browsers here** |
| 07 | independently testable engines | ports + in-memory fakes; E1/E2 framework-free | unit tests of E1/E2 run without Spring/DB; `ModuleDependencyTest` | Demonstrated |
| 08 | modular, no circular module dependencies | package rules | `ModuleDependencyTest` | Demonstrated for E1/E2/web layer (scope stated in architecture doc) |
| 09 | Windows 11 and Ubuntu 24.04 | Java/Node/Mongo cross-platform; `mvnw`, `mvnw.cmd`, `.ps1`, Docker | built & tested on Ubuntu 24.04 | Ubuntu: compile + tests. **Windows not executed** |
| 10 | valid JSON, correct HTTP codes | `GlobalExceptionHandler`, validation annotations, security handlers | `SecurityAndValidationIT`, Postman collection | **You run** |
| 11 | ≥ 80 % coverage of critical logic | JaCoCo in `pom.xml` (check rule on `engine.os.*`, `engine.daa.*`) | `results/backend-coverage-unit-tests.txt` | E1 85-93 %, E2 95-97 % measured; E3 not measured (needs Docker) |
| 12 | recover from processing, DB and notification failures | retries, recovery, outbox, isolated listeners | `StockEngineTest` (retry, exhaustion, crash replay, recovery, listener failure); notification-retry demo | Processing: demonstrated. DB/notification: **You run** (demo scenario + IT) |
| 13 | ≥ 10,000 medicine & batch records, API < 2 s | indexes, paged queries, projections of counts | `database/scripts/bulk-data.js` + `load-tests/api-latency.mjs` | **You run** |
| 14 | ≥ 99.5 % success in 10,000-event load, no crashes | as NFR-01 | `StockEngineLoadTest`, `http-load.mjs` | Engine: 100 % measured here. **You run** (HTTP) |
| 15 | deny unauthorised operations | `@PreAuthorize` on every endpoint, JWT filter | `ControllerSecurityCoverageTest` (static, mutation-checked), `SecurityAndValidationIT`, Postman negatives | Static guard demonstrated; runtime **You run** |
| 16 | zero partial stock transactions after forced failure | Mongo transaction, or journal + compensation | rollback demo scenario, `EngineAndDatabaseIT.injectedFailureAfterFirstBatchRollsEverythingBack` | **You run** (needs Mongo) |
| 17 | audit all stock-changing operations (user, timestamp, action, medicine) | `StockPostProcessor` + `AuditService` | `EngineAndDatabaseIT.everyStockEventIsAudited` | **You run** |
| 18 | role-based data access | staff-scoped history, role-aware summary, audit category filter | `SecurityAndValidationIT` | **You run** |
| 19 | ≥ 99 % availability over 8 h | health endpoint, stateless app, outbox/recovery | `load-tests/soak.mjs --hours 8` | **You run** (8 h) |
| 20 | metrics refreshed ≤ 5 s | WebSocket push every 3 s + 4 s polling fallback; `engines/os/metrics` | Engine page shows "updated N s ago" | Built; **You run** |
