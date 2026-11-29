# SmartMed – E4: Web Technologies, API & Alert System

This package contains **only the E4 part** of the SmartMed project (extracted from the full 4-engine project).
SmartMed is a modular monolith with four engines: E1 Concurrency/OS, E2 DAA (priority heap), E3 Database, **E4 Web** (this package).

## What E4 covers

| Area | Location |
|---|---|
| React + TypeScript SPA (routing, role-aware nav, 20+ pages, hooks, services) | `smartmed-frontend/` |
| REST API controllers (16), DTOs/mapping, validation | `smartmed-backend/.../engine/web/controller`, `.../engine/web/dto` |
| Error model (`ApiError`, `ApiException`, `GlobalExceptionHandler`, `PageResponse`) | `smartmed-backend/.../common` |
| Authentication & authorization (JWT HS256, BCrypt, token revocation, login lockout, RBAC via `@PreAuthorize`) | `.../security`, `.../auth` |
| Real-time layer (WebSocket endpoint, JWT handshake, hub, live stock-update broadcast) | `.../engine/web/websocket`, `.../inventory/StockPostProcessor.java`, `smartmed-frontend/src/services/socket.ts`, `hooks/useRealtime.ts` |
| **Alert system** – detection (low / critical stock, expiry soon, expired) | `.../inventory/InventoryMonitorService.java`, `AlertType.java`, `LowStockAlert.java`, `engine/database/repository/LowStockAlertRepository.java` |
| **Alert system** – notification outbox, delivery channel, retry (max 5), failure simulation | `.../engine/web/notification/` |
| **Alert system** – UI (alerts page, notification bell) and API | `AlertsPage.tsx`, `NotificationBell.tsx`, `NotificationController.java`, `DashboardController.java` |
| Engine monitoring + live demo scenarios exposed over the API | `EngineStatusService.java`, `DemoScenarioService.java`, `EngineController.java` |
| Tests (unit / architecture / integration) | `smartmed-backend/src/test/.../{auth,security,architecture,integration,support}` |
| API docs & testing | `documentation/api/api-reference.md`, `postman/`, `load-tests/` |

## Integration points with the other engines (not included here)

E4 *uses* these classes from the other engines; they are not part of this submission:

- **E1 (OS/Concurrency):** `StockEngine`, `StockEvent`, `StockEventType`, `StockEventListener`, `EventResult`, `OsMetrics`, `SubmitOutcome`, `AllocationLine`
- **E2 (DAA):** `RestockPriorityScheduler`, `HeapSnapshot`, `PriorityCalculator`, `Criticality`
- **E3 (Database):** repositories (`UserRepository`, `MedicineRepository`, `SupplierRepository`, …), `Aggs`, `Pages`, `StockEventRecord`, `TransactionalExecutor`, `FailureInjector`
- **Shared domain services** called by the controllers: `medicine`, `batch`, `consumption`, `restock`, `purchaseorder`, `supplier`, `stockreceipt`, `users`, `audit`, `reports`

Because of this, the **backend in this package will not compile on its own**; it needs the other engines' sources from the full project. The **frontend is self-contained** and its tests/type-check/build run independently.

## Borderline files (included on purpose)

- `InventoryMonitorService.java` generates the alerts (E4 alert system) but also calls the restock heap (E2) when stock is low.
- `DashboardService.java` feeds the dashboard/alerts API endpoints.
- `DemoScenarioService.java` / `EngineStatusService.java` are web-layer services that orchestrate and report on E1–E3.

## Run the frontend only

```powershell
cd smartmed-frontend
npm ci
npm run dev        # needs a backend on the proxy target in vite.config.ts for live data
npm test
npm run typecheck
npm run build
```

## Run the full system
Use the complete project ZIP (all four engines) plus MongoDB replica set (`docker compose up -d mongo`), then
`mvnw spring-boot:run` in `smartmed-backend` and `npm run dev` in `smartmed-frontend`.
