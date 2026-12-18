# SmartMed - Real-Time Medicine Consumption Tracking & Intelligent Restock Dispatcher

A hospital-pharmacy platform built as a **modular monolith with four engines**:

| Engine | Subject | Implementation |
|---|---|---|
| **E1** Concurrency & Stock | Operating Systems | producer/consumer `BlockingQueue`, worker thread pool, per-medicine `ReentrantLock`s, retries, recovery, durable idempotency, FEFO |
| **E2** Priority Scheduling | DAA | **custom indexed max-heap** (no `PriorityQueue`) + weighted priority formula, live visualiser |
| **E3** Database | DBMS | MongoDB (13 collections + technical ones), atomic idempotent ledger, transactions, audit, indexes |
| **E4** Web | Web Technologies | React + TypeScript SPA, Spring Boot REST + WebSocket, JWT, RBAC, notifications |

Stack: React 18 · TypeScript · Vite · Tailwind · React Router · Axios · Recharts │ Java 21 · Spring Boot 3.3 · Spring Security + JWT ·
Spring Data MongoDB · WebSocket · Bean Validation · Maven · JUnit 5 · Mockito │ MongoDB 7 │ VS Code · Git · Postman.

> **Read this first - verification status.** The project was built in an environment *without* Maven Central, Docker or MongoDB.
> The pure-Java engines (E1, E2), the service logic and the frontend were compiled/tested/built there (**92 backend tests + 6
> frontend tests pass**, see `documentation/testing/test-report.md`). The Spring/MongoDB layer was compile-checked against API
> stubs only, and the Testcontainers integration tests, HTTP load tests and a browser run have **not been executed yet**.
> Expect to run `mvn verify` once and possibly fix small library-version issues. Details and the exact list: *Verification status* below.

---

## 1. Install the required software (Windows 11, PowerShell)

```powershell
winget install EclipseAdoptium.Temurin.21.JDK      # Java 21 LTS
winget install OpenJS.NodeJS.LTS                    # Node.js (22 LTS) + npm
winget install Git.Git
winget install Microsoft.VisualStudioCode
winget install Postman.Postman
# MongoDB - choose ONE option:
winget install Docker.DockerDesktop                 # option A (recommended): MongoDB in Docker
winget install MongoDB.Server MongoDB.Shell MongoDB.Compass.Full   # option B: native install (+ Compass GUI)
```
Open a **new** PowerShell window afterwards and check:
```powershell
java -version      # openjdk 21...
node -v; npm -v    # v22.x / 10.x
```
**Java setup:** if `java -version` shows another version or `JAVA_HOME` is missing:
```powershell
$jdk = (Get-ChildItem "C:\Program Files\Eclipse Adoptium\jdk-21*" | Select-Object -First 1).FullName
[Environment]::SetEnvironmentVariable("JAVA_HOME", $jdk, "User"); $env:JAVA_HOME = $jdk
```
**Maven** is not required: `.\mvnw.cmd` uses Maven from the PATH, or downloads Apache Maven 3.9.9 into `smartmed-backend\.mvn\` on first use
(`winget install Apache.Maven` also works). On Ubuntu 24.04 use `./mvnw`.

Recommended VS Code extensions are listed in `.vscode/extensions.json` (Extension Pack for Java, Spring Boot tools, MongoDB for VS Code, Tailwind CSS IntelliSense).

## 2. MongoDB (a replica set is needed for transactions)

**Option A - Docker (recommended).** From the repository root:
```powershell
docker compose up -d mongo          # single-node replica set rs0, initiated automatically
docker ps                           # smartmed-mongo should become "healthy" within ~30 s
```
**Option B - native Windows install** (no Docker):
```powershell
Stop-Service MongoDB -ErrorAction SilentlyContinue         # (Administrator shell) the MSI's default service occupies port 27017
.\database\scripts\start-mongo-replset.ps1                 # starts mongod --replSet rs0 and runs rs.initiate()
```
**Option C - plain standalone `mongod`** (no replica set): set `MONGODB_TRANSACTIONS=false`. Correctness is then provided by the
write-ahead allocation journal + per-document idempotency markers instead of multi-document transactions.

Connection string (all options): `mongodb://localhost:27017/smartmed?directConnection=true`.
**MongoDB Compass:** connect to `mongodb://localhost:27017/?directConnection=true` and open the `smartmed` database.
Explicit index script (optional, the backend creates indexes itself): `mongosh smartmed --file database/scripts/create-indexes.js`.

## 3. Configuration (environment variables)
Defaults work for local development. See `.env.example` for the full list.

| Variable | Default | Meaning |
|---|---|---|
| `MONGODB_URI` | `mongodb://localhost:27017/smartmed?directConnection=true` | database |
| `MONGODB_TRANSACTIONS` | `true` | multi-document transactions (needs replica set) |
| `JWT_SECRET` | dev-only placeholder | **set your own** (≥ 32 chars) for anything but a local demo |
| `SEED_ENABLED` / `SEED_RESET` | `false` / `false` | generate demo data on start / wipe and regenerate |
| `ENGINE_WORKERS`, `ENGINE_QUEUE_CAPACITY` | `8`, `10000` | concurrency engine |
| `PRIORITY_W_STOCK/CONSUMPTION/CRITICALITY/EXPIRY` | `0.40/0.25/0.20/0.15` | priority weights (normalised) |
| `SERVER_PORT`, `CORS_ALLOWED_ORIGINS` | `8081`, `http://localhost:5173,…` | |

## 4. Run the backend
```powershell
cd smartmed-backend
$env:SEED_ENABLED = "true"          # first start: creates demo users + data (skipped if data already exists)
.\mvnw.cmd spring-boot:run          # http://localhost:8081   (Swagger UI: /swagger-ui.html, health: /actuator/health)
```
When exposing the backend directly through a tunnel, point the tunnel at local port `8081`. A request to `/` returns
`401 Unauthorized` because the root route is not public; use `/actuator/health` to verify connectivity (`{"status":"UP"}`).
API routes under `/api/v1` still require authentication except the login route.
**Seed-data command** (regenerate everything from scratch, deterministic):
```powershell
$env:SEED_ENABLED = "true"; $env:SEED_RESET = "true"; .\mvnw.cmd spring-boot:run
# equivalent with program arguments:
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--smartmed.seed.enabled=true --smartmed.seed.reset=true"
```
In VS Code you can use *Run and Debug → "SmartMed backend (demo data)"* (`.vscode/launch.json`).

## 5. Run the frontend
```powershell
cd smartmed-frontend
npm install
npm run dev                         # http://localhost:5173  (proxies /api and /ws to localhost:8081)
```
To expose the Vite development frontend instead, point the tunnel at port `5173`; its `/api` and `/ws` requests are proxied
to the backend on port `8081`. Set `VITE_BACKEND_URL` if the backend is listening elsewhere. The tunnel hostname must be in
`allowedHosts` in `smartmed-frontend/vite.config.ts`.
One-shot alternative: `.\scripts\start-dev.ps1` (MongoDB + backend + frontend; add `-Reset` to regenerate demo data).
Everything in containers: `docker compose --profile app up -d --build` → backend on http://localhost:8081, UI on http://localhost:8082.

## 6. Demo accounts (DEVELOPMENT ONLY - created by the seeder)
| Role | Username | Password |
|---|---|---|
| Pharmacy Staff | `staff` | `Staff@12345` |
| Inventory Manager | `inventory` | `Inventory@12345` |
| Pharmacy Manager | `manager` | `Manager@12345` |

These are published demo credentials, not secrets: never use them (or the default `JWT_SECRET`) outside a local demo. Change a
password in *Profile & settings*, or create real users directly in MongoDB (BCrypt hash in `users.passwordHash`).

## 7. Run the tests
```powershell
cd smartmed-backend
.\mvnw.cmd test                     # 92 unit / architecture / engine-load tests - no Docker needed
.\mvnw.cmd verify                   # + integration tests (Testcontainers MongoDB, needs Docker Desktop) + JaCoCo (target\site\jacoco\index.html)
cd ..\smartmed-frontend
npm test; npm run build             # 6 unit tests, strict type-check + production build

# load / availability tests against the RUNNING system (Node 18+)
node load-tests/http-load.mjs --events 10000 --concurrency 100
mongosh smartmed --file database/scripts/bulk-data.js ; node load-tests/api-latency.mjs     # 10,000 medicines + batches
node load-tests/soak.mjs --hours 8                                                           # availability
```
Postman: import `postman/SmartMed.postman_collection.json` (+ environment), run folder **1 Authentication** first, then any folder
(69 requests with assertions, including negative authorisation tests and the six live demo scenarios).

## 8. How to use each engine
| Engine | Where to see it work |
|---|---|
| **E1 OS** | Sign in as `inventory`/`manager` → **Engine monitoring**: worker threads, queue length, processing/completed/failed/duplicates, latency (avg/p95/max), lock contention; refreshed every 3 s over WebSocket. Press **Concurrent 30 + 40 + 50 of 100**, *Duplicate flood*, *FEFO*, *Rollback* … to run real scenarios. As `staff`: **Record consumption**. |
| **E2 DAA** | **Restock queue** (heap order + factor breakdown), **Heap visualizer** (tree, backing array, index map, operation log, `peekMax`, validity flags), **Emergency restock** (manager), **Approvals** (inventory: approving the top task = `extractMax`). |
| **E3 Database** | MongoDB Compass → `smartmed`: the 13 collections (+ `stock_events`, `notifications`, `counters`, `revoked_tokens`), their indexes, `appliedEventIds`, allocation journal. UI: **Audit log**. `documentation/database/collections.md`. |
| **E4 Web** | The UI itself (20 screens), Swagger UI, Postman collection, WebSocket push (`/ws`), notifications bell, **Reports & analytics** (CSV/PDF export). |

Walk-through of all 16 demo scenarios: `documentation/testing/demo-scenarios.md`.

## 9. Project layout
```
SmartMed/
├── smartmed-backend/        Spring Boot (Maven)  src/main/java/com/smartmed/{config,security,common,auth,users,medicine,batch,consumption,
│                            inventory,restock,supplier,purchaseorder,stockreceipt,reports,audit,engine/{os,daa,database,web}}
├── smartmed-frontend/       React + TypeScript (src/{components,layouts,pages,features,hooks,services,types,utils})
├── database/                seed-data (reference JSON) · scripts (replica set, indexes, 10k bulk data)
├── documentation/           architecture · database · api · testing (plan, report, NFR matrix, demo scenarios)
├── postman/                 collection + environment
├── load-tests/              HTTP load, API latency, soak
├── scripts/                 start-dev.ps1
├── docker-compose.yml  .env.example  LICENSES.md  README.md
```

## 10. Verification status & what remains
**Completed and verified in the build environment:** E1 and E2 (real multi-threading, 10,000-event in-memory load: 100 % success, avg 227 ms),
priority formulas, restock life-cycle logic against the real heap, JWT/auth logic, PDF/CSV writers, architecture and authorisation
guards, frontend type-check/build/tests.

**Implemented but not yet executed (needs your machine - Docker/Maven Central/browser):**
the MongoDB ledger and transactions (E3) against a real database, the REST controllers / security chain / WebSocket under Spring,
the three integration test classes, the HTTP load/latency/soak scripts, the UI in a browser, Windows-specific scripts.
Known places where a first run may need a small fix are listed in `documentation/testing/test-report.md` §4.

**Known limitations:** notifications are delivered in-app / WebSocket only (no e-mail/SMS channel - the `NotificationChannel`
interface is the extension point); the *supplier* has no login (external participant, as specified); PDF reports are plain
monospaced tables; no multi-hospital / multi-site support; the generated demo passwords and default JWT secret are for local use only;
the UI has not had an accessibility audit or a usability study.

The `SmartMed.zip` you supplied contained a copy of the reference repository with a local `.env` file (database and security
settings). It is **not** included in this package. If any value in it is a real secret, treat it as exposed and rotate it.
