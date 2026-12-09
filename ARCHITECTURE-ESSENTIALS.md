# Architecture Essentials

The short version of `ARCHITECTURE.md`. Read this first; open the full document when you need detail.

## The system in one line
Offline-first Windows desktop app (Kotlin, Compose Desktop, local SQLite) for staff, a Laravel + MySQL API as the sync hub, and an Android app (Kotlin, Compose) for the owner's notifications and dashboards.

## Shops
Hardware and building materials (units, fractions, wholesale prices) and a pharmacy (batches, expiry, restricted items).

## Non-negotiable rules

1. **A sale must never need the internet.** The desktop app writes locally first, then syncs.
2. **Money is an integer in TZS.** Never floats. Quantities are `decimal(12,3)`.
3. **Transactions are append-only.** Sales, payments, stock movements and credit entries are never edited or deleted. Voids and refunds add reversing records.
4. **Stock is derived** from `stock_movements`. `stock_levels` is only a cache.
5. **Client-created records use UUIDv7 ids.** Every sync write is idempotent by that id.
6. **Receipt numbers are `{shop_code}-{device_code}-{sequence}`** so offline devices never collide.
7. **Customer balance = sum of `credit_entries`.** No editable balance field.
8. **`sale_items` stores price, cost and unit at the time of sale.**
9. **Every row has `shop_id`**; every query and every sync batch is scoped to the shops the user or device may access.
10. **Authorization is enforced on the server** for every call, and locally on the desktop for offline safety.
11. **Pharmacy sells FEFO** (oldest unexpired batch first) and blocks expired batches on client and server.
12. **Sensitive actions write to `audit_logs`**: void, refund, discount, price change, stock adjustment, restricted-item sale.
13. **Notifications are queued after the server commits**, never in the request path.
14. **Always show sync status** (online, pending count, last sync) on desktop, and last sync per shop in the owner app.
15. **Display in Africa/Dar_es_Salaam, store in UTC.**

## Sync in three lines
Push the outbox (`POST /sync/push`), pull changes after a cursor (`GET /sync/pull`), repeat on a timer and on events. Append-only ledgers plus UUIDs mean offline computers merge without conflicts.

## Layers
- Backend: Controller (validate, authorize) → Service (rules, transactions) → Model. Events and queued Jobs for side effects.
- Desktop and Android: UI → ViewModel → Repository → local DB or API. No business rules in composables.
- Shared module: models, API client, sync protocol, pricing, unit conversion, FEFO selection.

## Roles
Owner (everything), Manager (assigned shops), Cashier (sales and credit payments), Pharmacist (cashier plus batches and restricted items).

## Owner notifications
Primary: daily sales summary per shop. Optional: low stock, near-expiry, credit given or paid, voids, refunds, price changes, adjustments, large sale (off by default).

## Out of scope for v1
Accounting, payroll, supplier management, mobile-money API, SaaS features, browser staff client, thermal printer and barcode hardware integration, desktop auto-update.
