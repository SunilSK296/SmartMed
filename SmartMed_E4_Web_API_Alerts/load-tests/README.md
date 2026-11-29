# Load & availability tests

These scripts measure the non-functional targets against the **running system** (real REST API + MongoDB).
Targets are goals - the scripts *measure* them and print PASS/FAIL; nothing here is a pre-recorded result.

| Script | Measures | Requirement |
|---|---|---|
| `http-load.mjs` | 10,000 consumption events, ≥100 simultaneous requests, success rate, latency, stock conservation, duplicate rejection | NFR-01, 02, 03, 04, 14 |
| `api-latency.mjs` | Response time of list/search/dashboard/report endpoints with ≥10,000 medicines and batches | NFR-13 |
| `soak.mjs` | Availability over a long run (default 8 h) | NFR-19 |

The engine-only variant (in-memory ledger, no HTTP/DB) runs as a JUnit test: `StockEngineLoadTest` → `target/reports/engine-load-test.txt`.

```powershell
# backend + MongoDB must be running with demo data (SEED_ENABLED=true)
node load-tests/http-load.mjs --events 10000 --concurrency 100

# 10,000 medicines / ~15,000 batches, then latency
mongosh smartmed --file database/scripts/bulk-data.js
node load-tests/api-latency.mjs --rounds 20
mongosh smartmed --file database/scripts/drop-bulk-data.js     # clean up

node load-tests/soak.mjs --hours 8 --interval 5               # or --hours 0.1 for a quick check
```

Requires Node 18+ (built-in `fetch`). Reports are written to `load-tests/results/`.
Options: `--base http://host:8081/api/v1`, `--events`, `--concurrency`, `--units`, `--rounds`, `--limitMs`.
