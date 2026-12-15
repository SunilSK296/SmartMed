# Database design (E3) - MongoDB

MongoDB **7** (replica set for transactions). Spring Data MongoDB maps the documents in the domain packages;
`spring.data.mongodb.auto-index-creation=true` creates every index below on start-up
(`database/scripts/create-indexes.js` creates the same indexes explicitly - handy in MongoDB Compass).

MongoDB has **no foreign keys**. References (`typeId`, `supplierId`, `medicineId`, `batchId`, `purchaseOrderId`) are plain
string ids validated by the services before every write; deleting a referenced medicine deactivates it instead.

## The 13 required collections

| # | Collection | Purpose | Key fields | Indexes |
|---|---|---|---|---|
| 1 | `medicine_types` | categories | `name`, `description`, `active` | **unique** `name` |
| 2 | `medicines` | master record + denormalised stock | `code`, `name`, `typeId`, `reorderLevel`, `criticalLevel`, `criticality`, `totalQuantity`, `avgDailyConsumption`, `appliedEventIds`, `demo`, `version` | **unique** `code`; `name`; `typeId`; `{active, name}` |
| 3 | `users` | accounts | `username`, `email`, `passwordHash` (BCrypt), `role`, `active` | **unique** `username`, **unique** `email` |
| 4 | `stock_batches` | batch-level inventory | `medicineId`, `batchNumber`, `quantity`, `initialQuantity`, `expiryDate`, `supplierId`, `appliedEventIds`, `version` | **unique** `{medicineId, batchNumber}`; `{medicineId, expiryDate, receivedDate}` (FEFO); `{expiryDate, quantity}`; `appliedEventIds` |
| 5 | `consumption_log` | one row per completed consumption | `eventId`, `medicineId`, `quantity`, `department`, `userId`, `consumedAt` | **unique** `eventId`; `{medicineId, consumedAt}`; `{department, consumedAt}`; `userId`; `consumedAt` |
| 6 | `consumption_allocations` | FEFO allocation of a consumption across batches (also the write-ahead journal) | `eventId`, `batchId`, `batchNumber`, `quantity` | **unique** `{eventId, batchId}` |
| 7 | `low_stock_alerts` | low / critical stock and expiry alerts | `medicineId`, `type`, `status`, `openKey`, `message` | **sparse unique** `openKey` (one OPEN alert per medicine/type/batch); `{status, createdAt}` |
| 8 | `reorder_tasks` | restock requests (OPEN ones mirror the heap) | `medicineId`, `status`, `computedScore`, `priorityScore`, factor fields, `emergency*`, `activeKey` | **sparse unique** `activeKey` (one active task per medicine); `{status, priorityScore}` |
| 9 | `suppliers` | external suppliers | `name`, `contactPerson`, `leadTimeDays`, `active` | **unique** `name` |
| 10 | `purchase_orders` | orders | `poNumber`, `supplierId`, `status`, `taskId`, totals | **unique** `poNumber`; `{status, createdAt}`; `supplierId` |
| 11 | `purchase_order_items` | order lines | `purchaseOrderId`, `medicineId`, `quantityOrdered`, `quantityReceived` | **unique** `{purchaseOrderId, medicineId}` |
| 12 | `stock_receipts` | delivered lines | `eventId`, `receiptNumber`, `purchaseOrderId`, `batchNumber`, `quantity` | **unique** `eventId`; `receiptNumber`; `purchaseOrderId` |
| 13 | `audit_log` | append-only audit trail | `timestamp`, `username`, `role`, `category`, `action`, `entity*`, `medicineId`, `details` | `timestamp`; `{category, timestamp}`; `{medicineId, timestamp}` |

## Technical collections (allowed extras)

| Collection | Purpose |
|---|---|
| `stock_events` | **durable event status + idempotency**: `_id = eventId`, `status` (QUEUED → PROCESSING → COMPLETED / FAILED), attempts, worker, latency, result, `duplicateCount`; indexes `{status, submittedAt}`, `medicineId` |
| `notifications` | notification outbox: `status` (PENDING/DELIVERED/FAILED), `attempts`, `nextAttemptAt`, audience roles, `readBy` |
| `revoked_tokens` | JWT denylist written on logout; TTL index (`expireAfterSeconds: 0` on `expiresAt`) removes entries automatically |
| `counters` | atomic sequences for `PO-yyyyMMdd-0001` and `GRN-yyyyMMdd-0001` numbers |

## Integrity mechanisms

| Concern | Mechanism |
|---|---|
| Unique constraints | unique / sparse-unique indexes above; violations surface as HTTP 409 (`DuplicateKeyException`) |
| No negative stock | atomic conditional update `quantity >= take` |
| Idempotency | `stock_events._id`, `consumption_log.eventId`, `stock_receipts.eventId`, `appliedEventIds` filters |
| Atomic multi-document update | multi-document transaction (replica set), otherwise journal + compensation |
| Optimistic concurrency | `@Version` + explicit `version` filter on medicine / batch / supplier updates → HTTP 409 `CONCURRENT_MODIFICATION` |
| Ledger vs. UI edits | UI edits use targeted `$set`, never `save()`, so `totalQuantity` can't be overwritten by a stale document |
| Referential checks | service-level validation (see top) |
| Audit | every stock event (success and failure), medicine/supplier/PO/receipt change, restock decision, login/logout is appended to `audit_log` |
| Error recovery | event store + `recover()`; retryable failures re-queued; notification outbox |

## FEFO query (collection 4)
```
find({ medicineId, quantity: {$gt: 0}, expiryDate: {$gte: today} }).sort({ expiryDate: 1, receivedDate: 1, _id: 1 })
```
served by the `fefo` index. Expired batches are never allocated; the hourly sweep (or *Run expiry sweep*) writes them off with
idempotent `WRITE_OFF` events (`expiry-writeoff-<batchId>-<date>`).

## Windows-compatible replica set
`docker compose up -d mongo` (single-node replica set, auto-initiated) **or** `database/scripts/start-mongo-replset.ps1`
for a native install (MongoDB Community Server + mongosh via `winget`). Connection string:
`mongodb://localhost:27017/smartmed?directConnection=true`. For a plain standalone `mongod` set `MONGODB_TRANSACTIONS=false`.
