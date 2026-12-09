# Architecture: Shop Manager (working name)

## 1. System overview

```
 Windows Desktop App      ───────┐
 (/desktop: Compose, SQLite)     │   HTTPS (JSON)
   │ uses /shared (KMP)          │   POST /api/v1/sync/push
   └─────────────────────────────┤   GET  /api/v1/sync/pull
                                 ▼
                        ┌──────────────────┐        ┌───────────┐
                        │  Laravel backend │ ─────► │   MySQL   │
                        │  (/backend:      │        └───────────┘
                        │   API sync hub)  │        ┌───────────┐
                        │                  │ ─────► │   Redis   │  queues, cache
                        └──────────────────┘        └───────────┘
                                 │  ▲
                        FCM push │  │ HTTPS (JSON)
                                 ▼  │
                        Android owner app (/android: Kotlin/Compose)
```

- **Desktop app (`/desktop`):** Offline-first Windows app (Kotlin, Compose Desktop, local SQLite) used by staff for sales, stock, credit, and expenses.
- **Shared module (`/shared`):** Kotlin Multiplatform module shared by desktop and Android: domain models, API client, sync protocol, pricing, unit conversions, and pharmacy FEFO selection.
- **Backend (`/backend`):** Laravel + MySQL API-only hub under `/api/v1`, central source of truth, sync coordinator, report generator, and notification dispatcher.
- **Android owner app (`/android`):** Kotlin + Jetpack Compose + Room cache + FCM push notifications for dashboards, alerts, and daily summaries.

## 2. Components

### 2.1 Backend (Laravel + MySQL)
- API-only under `/api/v1`, token auth via Laravel Sanctum.
- Queue workers (Redis) for FCM notifications, report exports, and end-of-day summaries.
- Scheduler (cron) for daily summaries, near-expiry checks, and overdue-credit checks.
- Thin controllers (validation via Form Requests, authorization via Policies); domain logic lives in Service classes.

### 2.2 Desktop app (Windows, offline-first)
- Kotlin + Compose Desktop + local SQLite, packaged as a Windows `.msi` installer (`:desktop:packageMsi`).
- MVVM with unidirectional data flow; no business rules in composables.
- All daily operations write to the local SQLite database first and enqueue sync outbox records; background sync pushes/pulls whenever connectivity is available.
- Always displays online/offline status, pending outbox count, and last sync timestamp.

### 2.3 Shared KMP module (`/shared`)
- Shared data models, serialization, HTTP API client, sync outbox/cursor protocol, unit conversion math (`decimal(12,3)`), retail/wholesale pricing, and pharmacy FEFO batch selection.

### 2.4 Android owner app (`/android`)
- Kotlin, Jetpack Compose, MVVM, Room local cache, Firebase Cloud Messaging (FCM).
- Mostly read-only: per-shop and combined dashboards, last-sync status per shop, notification inbox, credit overview, and selected owner actions.

## 3. Data model (core tables)

All money columns are **integers in TZS** (never floats). All quantity columns are `decimal(12,3)`. Timestamps are stored in **UTC** and displayed in **Africa/Dar_es_Salaam**. Client-created transactional records use **UUIDv7** primary keys. All shop-scoped tables carry `shop_id`.

| Table | Purpose |
|-------|---------|
| `shops` | Physical shops (`code`, `name`, `shop_type`: `hardware`/`pharmacy`, `allow_negative_stock`, `closing_time`) |
| `users` | Staff and owner accounts |
| `shop_user` | User-to-shop assignments with `role` (`owner`, `manager`, `cashier`, `pharmacist`) |
| `devices` | Registered desktop/mobile devices per shop (`device_code`, `name`, `platform`, `last_sync_at`, `active`) |
| `categories` | Product categories per shop |
| `products` | `sku`, `barcode`, `name`, `base_unit`, `cost_price`, `retail_price`, `wholesale_price`, `low_stock_threshold`, `is_prescription_only`, `is_controlled`, `active` |
| `product_units` | Sellable units and `conversion_factor` to `base_unit`, plus optional unit-specific `retail_price` / `wholesale_price` |
| `batches` | Pharmacy batches (`shop_id`, `product_id`, `batch_number`, `expiry_date`, `cost_price`, `active`) |
| `stock_levels` | Cached current quantity per `(shop_id, product_id, batch_id)` |
| `stock_movements` | Append-only ledger (`sale`, `stock_in`, `adjustment`, `void`, `refund`, `stocktake`) with `quantity` in base units and `reason` |
| `stocktakes` / `stocktake_items` | Physical stock counts and variance records |
| `customers` | Customer directory per shop (`name`, `phone`) |
| `sales` | Sale header (`id` UUIDv7, `shop_id`, `device_id`, `cashier_id`, `customer_id`, `receipt_number`, `price_tier`, totals, `status`, `voided_sale_id`) |
| `sale_items` | Line items storing `unit_name`, `quantity`, `base_quantity`, `unit_price`, `unit_cost`, `discount_amount`, `batch_id` at time of sale |
| `payments` | Append-only payments (`cash`, `mobile_money` + provider, `credit`, `credit_payment`) |
| `credit_entries` | Append-only customer debt ledger (`charge`, `payment`, `adjustment`) |
| `expenses` | Shop expenses with category and note |
| `dispensing_logs` | Restricted-medicine dispensing log (patient/prescriber notes, pharmacist, `sale_id`) |
| `device_tokens` | FCM tokens for owner Android devices |
| `notification_settings` | Per-owner switches and thresholds (daily summary, low stock, near-expiry, credit, voids, large sale) |
| `daily_summaries` | Computed end-of-day totals per shop |
| `audit_logs` | Append-only log of sensitive actions (who, what, when, old and new values) |

### Key rules
- `stock_levels` is a cached total; `stock_movements` is the source of truth and can rebuild it.
- `sale_items` snapshots `unit_price`, `unit_cost`, and `unit_name` at the time of sale so later edits never alter history.
- Pharmacy `stock_in`, `sale_items`, and `stock_movements` carry a batch id; client and server allocate the earliest unexpired batch first and reject expired batches.
- Restricted medicine sales require an owner or pharmacist and append a dispensing log tied to the sale, product, batch, and pharmacist.
- A customer's balance is the sum of `credit_entries`, never a mutable balance column.
- Sales, payments, stock movements, and credit entries are append-only; voids/refunds create reversing entries.

## 4. Key flows

### 4.1 Offline sale & sync
1. Cashier builds a cart in the desktop app (using `/shared` pricing, unit conversion, and FEFO batch selection).
2. Desktop validates permissions locally, blocks expired pharmacy batches, generates a UUIDv7 `id` and `{shop_code}-{device_code}-{sequence}` receipt number, and commits the sale, items, payments, stock movements, and credit entries to local SQLite in a single transaction, plus an outbox entry.
3. Background sync pushes outbox batches to `POST /api/v1/sync/push`.
4. Backend processes each record idempotently by its UUIDv7 `id` inside a DB transaction, validates shop scoping, authorization, and pharmacy expiry rules, updates `stock_levels`, and emits post-commit domain events.
5. Desktop pulls updates from other devices/admin changes via `GET /api/v1/sync/pull?cursor=...`.

### 4.2 Stock consistency across multiple devices
- Stock changes only occur via append-only `stock_movements`.
- Multiple PCs in the same shop never overwrite a quantity column; syncing merges movements by UUIDv7 and recalculates `stock_levels`.
- Whether negative stock is allowed is a per-shop setting (default: blocked locally and flagged on sync if concurrent offline sales caused a shortfall).

### 4.3 Notifications
1. A domain event fires after the server transaction commits (`SaleCompleted`, `StockLow`, `NearExpiryDetected`, `SaleVoided`, `CreditGiven`, etc.).
2. A listener checks the owner's `notification_settings` and thresholds.
3. A queued job sends the push through FCM to the owner's registered devices and stores an inbox record for the Android app.

### 4.4 End-of-day summary
Scheduler runs per shop at the shop's closing time, computes totals (sales, profit, credit given, stock alerts), stores a `daily_summaries` row, and queues an FCM push.

## 5. Authentication and authorization

- Staff authenticate with email/phone + password; API issues Sanctum tokens; devices register a `device_code` scoped to a `shop_id`.
- Roles: `owner`, `manager`, `cashier`, `pharmacist`.
- Enforced server-side via Laravel Policies on every endpoint and sync batch, and locally on desktop for offline safety.
- Every query and sync batch is scoped to the `shop_id`(s) the user or device is authorized to access.
- Sensitive actions (void, refund, discount over limit, price change, stock adjustment, restricted-item sale) always write to `audit_logs`.

## 6. API conventions

- Base path `/api/v1`, JSON only, `snake_case` fields.
- Standard validation error shape: `{ "message": "...", "errors": { "field": ["..."] } }`.
- Pagination on all list endpoints.
- Money as integer `TZS`; quantities as decimal strings/numbers (`decimal(12,3)`); timestamps as ISO 8601 in `UTC`.
- Sync endpoints (`POST /api/v1/sync/push`, `GET /api/v1/sync/pull`) are versioned and idempotent by client UUIDv7.

## 7. Deployment

- Single VPS running Nginx, PHP-FPM, MySQL, Redis, and a Supervisor-managed queue worker.
- HTTPS with Let's Encrypt.
- Daily automated MySQL backup copied off the server, plus local SQLite backup export on desktop.
- Environments: local, staging, production. Staging uses its own database and FCM project.

## 8. Security

- Passwords hashed with bcrypt or argon2.
- Rate limiting on login and API endpoints.
- Input validated server-side with Form Requests.
- Secrets only in environment variables, never committed.
- Audit log is append-only.

## 9. Testing

- Backend: `php artisan test` (feature & unit tests for auth, shop scoping, money/stock ledgers, sync idempotency, FEFO/expiry, credit).
- Shared KMP: `./gradlew :shared:allTests` (unit conversion, pricing, FEFO, sync serialization).
- Desktop & Android: `./gradlew :desktop:test`, `./gradlew :android:test`, `./gradlew lint`.

## 10. Decisions log

| Decision | Choice | Reason |
|----------|--------|--------|
| Staff client | Windows Compose Desktop + SQLite | Offline-first reliability during internet drops |
| Shared logic | Kotlin Multiplatform (`/shared`) | Single implementation of pricing, units, FEFO, sync |
| Backend | Laravel + MySQL | Fast API development, queues, policies, migrations |
| Owner client | Android (Kotlin/Compose + FCM) | Push summaries and remote visibility |
| Money | Integer TZS | No floating-point rounding errors |
| Stock & Credit | Append-only ledgers | Auditable, rebuildable, conflict-free offline merging |
