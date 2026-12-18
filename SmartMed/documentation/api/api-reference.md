# REST API reference (`/api/v1`)

Interactive OpenAPI documentation is served by the running backend: **http://localhost:8081/swagger-ui.html**
(raw spec: `/v3/api-docs`). A ready-to-run Postman collection is in `postman/`.

* JSON in / out, versioned prefix `/api/v1`, `Authorization: Bearer <jwt>` (except login).
* Pagination: `?page=0&size=20&sort=field,asc` → `{content, page, size, totalElements, totalPages}` (max size 200).
* **Errors** always have the same shape and an appropriate status:
  `{timestamp, status, error, code, message, path, details[]}` - 400 validation, 401 unauthenticated, 403 forbidden,
  404 not found, 409 conflict / concurrent modification / duplicate key, 422 business rule (e.g. `INSUFFICIENT_STOCK`),
  429 too many login attempts, 503 queue full / transient failure.
* Idempotency: `POST /consumption` accepts the header `Idempotency-Key` (or body `eventId`); `POST /stock-receipts` accepts
  `idempotencyKey`. Replaying a key returns **200** with `duplicate: true` and never re-applies the change.

Roles: **S** = Pharmacy Staff, **I** = Inventory Manager, **P** = Pharmacy Manager.

## Authentication
| Method & path | Roles | Notes |
|---|---|---|
| `POST /auth/login` | public | `{username, password}` → `{token, tokenType, expiresAt, user}` |
| `POST /auth/logout` | any | revokes the presented token |
| `GET /auth/me` | any | current user |
| `GET·PUT /users/me`, `POST /users/me/password` | any | profile / settings |
| `GET /meta` | any | departments, criticalities, roles, event types |

## Medicines and categories
| Method & path | Roles |
|---|---|
| `GET /medicines?q&typeId&criticality&stockStatus(OK/LOW/CRITICAL/OUT)&active` , `GET /medicines/{id}` | S I P |
| `POST /medicines`, `PUT /medicines/{id}`, `DELETE /medicines/{id}` (204 deleted / 200 deactivated) | **P** |
| `GET /medicine-types` | S I P |
| `POST·PUT·DELETE /medicine-types[/{id}]` | **P** |

## Batches, consumption, stock events
| Method & path | Roles | Notes |
|---|---|---|
| `GET /batches?medicineId&status(ACTIVE/EXPIRED/DEPLETED)&expiringWithinDays&supplierId` , `GET /batches/{id}` | S I P | |
| `POST /batches` | **I** | submitted as a RECEIPT event through E1 |
| `PUT /batches/{id}` | **I** | metadata under optimistic lock (`version`); a different `quantity` becomes an ADJUSTMENT event |
| `POST /consumption` | **S** | 201 applied · 200 duplicate · 202 still processing · 422 insufficient stock · 503 queue full |
| `GET /consumption?medicineId&department&from&to` | S (own entries) I P (all) | |
| `POST /stock-events?wait=true\|false` | CONSUMPTION: **S**; RECEIPT / ADJUSTMENT / WRITE_OFF: **I** | generic engine access |
| `GET /stock-events`, `GET /stock-events/{id}` | I P (S: own event) | durable event status |

## Restock
| Method & path | Roles |
|---|---|
| `GET /restock/tasks?status`, `GET /restock/tasks/{id}` | I P |
| `GET /restock/tasks/priority` (OPEN tasks in heap order, with rank) | I P |
| `POST /restock/tasks/emergency` `{medicineId, reason (≥10 chars), overrideScore?}` | **P** |
| `POST /restock/tasks/{id}/approve` `{note?}`, `POST /restock/tasks/{id}/reject` `{note (required)}` | **I** |

## Suppliers, purchase orders, receipts
| Method & path | Roles |
|---|---|
| `GET /suppliers`, `GET /suppliers/{id}` | I P |
| `POST /suppliers`, `PUT /suppliers/{id}` | **I** |
| `POST /purchase-orders`, `POST /purchase-orders/{id}/send`, `POST /purchase-orders/{id}/cancel` | **I** |
| `GET /purchase-orders`, `GET /purchase-orders/{id}` | I P |
| `POST /stock-receipts` `{purchaseOrderId, idempotencyKey?, lines[{medicineId, batchNumber, quantity, expiryDate}]}` | **I** |
| `GET /stock-receipts?purchaseOrderId&medicineId` | I P |

## Dashboard, reports, audit, notifications
| Method & path | Roles | Notes |
|---|---|---|
| `GET /dashboard/summary` | S I P | staff receive no restock / procurement figures |
| `GET /dashboard/stock-alerts?type&status` | S I P | |
| `GET /dashboard/analytics?days` | I P | |
| `GET /reports/consumption?from&to&format=json\|csv\|pdf` | **P** | medicine-wise + department-wise |
| `GET /reports/stock?format=json\|csv\|pdf` | I P | |
| `GET /audit-logs?category&action&username&medicineId&from&to` | I (STOCK/RESTOCK/PROCUREMENT only) · P (all) | |
| `GET /notifications`, `GET /notifications/unread-count`, `POST /notifications/{id}/read`, `POST /notifications/read-all` | S I P | role-targeted |
| `POST /inventory/expiry-sweep` | **I** | writes off expired batches through the engine |
| `POST /inventory/evaluate` | I P | re-evaluates every medicine |

## Engine monitoring and demonstrations (I, P)
| Method & path | Notes |
|---|---|
| `GET /engines/status` | health + key figures of E1…E4 |
| `GET /engines/os/metrics` | workers, queue length, processing/completed/failed/duplicates, latency (avg/p95/max), locks |
| `GET /engines/daa/heap` | the live heap: array, tree links, validity, statistics, operation log |
| `GET /engines/daa/tasks` | tasks in heap order |
| `POST /engines/daa/recalculate` · `POST /engines/daa/rebuild` | recalculate all priorities · rebuild heap from the database |
| `POST /engines/os/demo/{concurrent\|duplicate\|insufficient\|fefo\|rollback\|notification-retry}` | live scenarios on the DEMO medicine |

## WebSocket - `ws://localhost:8081/ws?token=<jwt>`
Handshake is authenticated with the JWT. Messages are `{"type": "...", "payload": {...}}`, delivered only to the roles concerned:

| type | audience | payload |
|---|---|---|
| `notification` | roles in the notification audience | `id, type, severity, title, message, createdAt` |
| `stock-update` | everyone | `medicineId, medicineName, type, resultingTotal` |
| `engine-metrics` | I, P - every 3 s (NFR-20: ≤ 5 s) | `os` (OsMetrics), `heap` (size, valid, highest) |
