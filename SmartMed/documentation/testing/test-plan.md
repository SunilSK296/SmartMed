# Test plan

| Level | Tooling | Location | Needs |
|---|---|---|---|
| Unit - E1 OS engine | JUnit 5, in-memory ledger/store (`engine/os/support`) | `src/test/java/.../engine/os` | nothing |
| Unit - E2 DAA engine | JUnit 5 | `.../engine/daa` | nothing |
| Unit - services/security | JUnit 5 + Mockito | `auth`, `security`, `consumption`, `restock`, `inventory`, `reports` | nothing |
| Architecture guards | JUnit 5 (source scan) | `.../architecture` | nothing |
| Engine load | JUnit 5 | `.../load/StockEngineLoadTest` | nothing |
| Database / transactions / unique constraints / audit | Testcontainers MongoDB 7 replica set | `.../integration/EngineAndDatabaseIT` | Docker |
| Web: authentication, RBAC, validation, dashboard, reports | Testcontainers + `java.net.http` | `.../integration/SecurityAndValidationIT`, `EndToEndWorkflowIT` | Docker |
| Full workflow (consumption → restock receipt) | same | `EndToEndWorkflowIT` | Docker |
| HTTP load / latency / soak | Node scripts | `load-tests/` | running system |
| API regression | Postman collection (69 requests, tests included) | `postman/` | running system |
| Frontend unit / type check / build | Vitest, `tsc`, Vite | `smartmed-frontend` | Node |

## Requirement → test map (functional)
| FR | Verified by |
|---|---|
| 01 login & roles | `AuthServiceTest`, `JwtServiceTest`, `SecurityAndValidationIT`, `ControllerSecurityCoverageTest` |
| 02 medicine CRUD/search/filter | `SecurityAndValidationIT`, Postman folder 2 |
| 03 batch inventory | `EngineAndDatabaseIT`, Postman folder 3 |
| 04 record consumption | `ConsumptionServiceTest`, `EndToEndWorkflowIT`, Postman folder 4 |
| 05-07 simultaneous events, queue/workers, synchronisation | `StockEngineTest`, `MedicineLockManagerTest`, `StockEngineLoadTest`, `EngineAndDatabaseIT` |
| 08 duplicate prevention | `StockEngineTest.duplicateRejection`, `replayReturnsStoredResult`, IT, demo "duplicate" |
| 09 transactional update & rollback | `StockEngineTest.crashBetweenApplyAndStatus`, `EngineAndDatabaseIT`, demo "rollback" |
| 10 FEFO & expired write-off | `StockEngineTest.fefoAllocation`, `EngineAndDatabaseIT.fefo…`, demo "fefo", expiry sweep |
| 11-12 reorder / low / critical / expiry detection | `InventoryMonitorService` (IT), `PriorityInputsFactoryTest`, seeded demo data |
| 13-14 priority + indexed max-heap | `PriorityCalculatorTest`, `IndexedMaxHeapTest`, `RestockPrioritySchedulerTest`, `RestockServiceTest` |
| 15 emergency override | `RestockServiceTest`, `EndToEndWorkflowIT.emergencyRestockAndRejectionFlow` |
| 16 approve / reject | `RestockServiceTest`, IT |
| 17 suppliers, POs, receipts | `EndToEndWorkflowIT`, Postman folder 7 |
| 18 dashboards | `EndToEndWorkflowIT`, `SecurityAndValidationIT` |
| 19 reports + PDF/CSV | `ReportWritersTest` (writers; PDF also validated with an independent reader), `EndToEndWorkflowIT.reportsAndExports` |
| 20 notifications | demo "notification-retry", IT |

## Running everything
```powershell
cd smartmed-backend
.\mvnw.cmd test            # unit + architecture + engine load tests (no Docker needed)
.\mvnw.cmd verify          # + integration tests (needs Docker), JaCoCo report + coverage rule
# reports: target/surefire-reports, target/failsafe-reports, target/site/jacoco/index.html, target/reports/engine-load-test.txt
cd ..\smartmed-frontend
npm test; npm run build
```
