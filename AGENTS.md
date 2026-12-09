# AGENTS.md

Instructions for AI coding agents working in this repository.

## Project
Shop Manager (working name): a POS and shop-management system for the owner's own shops, a building-materials and hardware business and a pharmacy.

- **Desktop app (Windows):** Kotlin, Compose Desktop, local SQLite, offline-first. Used by staff.
- **Android app:** Kotlin, Jetpack Compose. Used by the owner for notifications and dashboards.
- **Backend:** Laravel + MySQL, API only, sync hub.

Read these before changing anything:
1. `ARCHITECTURE-ESSENTIALS.md` (rules you must not break)
2. `PRD.md` (what we are building and what is out of scope)
3. `ARCHITECTURE.md` (detail, when needed)

## Repository layout (planned)

```
/backend      Laravel API (sync, auth, reports, notifications)
/shared       Kotlin Multiplatform module (models, API client, sync, pricing, units, FEFO)
/desktop      Compose Desktop app and Windows installer
/android      Android owner app
/docs         Extra notes and decisions
PRD.md
ARCHITECTURE.md
ARCHITECTURE-ESSENTIALS.md
AGENTS.md
CLAUDE.md
```

Adjust this section as the real layout settles.

## Setup and commands

Backend (from `/backend`):
```
composer install
cp .env.example .env && php artisan key:generate
php artisan migrate --seed
php artisan serve
php artisan queue:work
php artisan test
./vendor/bin/pint
```

Kotlin projects (from the repository root, where the Gradle build lives):
```
./gradlew :shared:allTests
./gradlew :desktop:run
./gradlew :desktop:packageMsi
./gradlew :android:assembleDebug
./gradlew :android:test
./gradlew lint
```

## Hard rules

- A sale must work with no internet: write to the local database first, sync later.
- Money is an integer in TZS. Never floats. Quantities are `decimal(12,3)`.
- Sales, payments, stock movements and credit entries are append-only. Never edit or delete them; add reversing entries.
- Stock is derived from `stock_movements`. `stock_levels` is a cache.
- Client-created records use UUIDv7 ids and every sync write is idempotent.
- Receipt numbers follow `{shop_code}-{device_code}-{sequence}`.
- Customer balance is derived from `credit_entries`.
- Scope every query and every sync batch by `shop_id` and by the shops the user or device can access.
- Enforce authorization on the server with policies and on the desktop for offline safety.
- Pharmacy selling is FEFO and must block expired batches.
- Controllers stay thin; business logic lives in services (backend) or the shared module (clients).
- Send notifications from queued jobs after the server commits.
- Write sensitive actions to `audit_logs`.

## Coding conventions

- Laravel: PSR-12, Form Requests, API Resources, policies.
- API: `/api/v1`, JSON, snake_case, paginated lists.
- Kotlin: MVVM, unidirectional data flow, no business rules in composables, coroutines and Flow for async work.
- Local database changes need a numbered migration; the sync API stays versioned.
- Descriptive names; small single-purpose functions.
- Add or update tests with every change to sales, stock, credit, sync or permissions.

## Workflow

- Small, focused changes. One concern per commit, with a short imperative message such as `Add stock-in endpoint`.
- Run tests and the style tool before declaring work done.
- Do not add dependencies without a clear reason; mention any you add.
- Do not change the data model without a migration and an update to `ARCHITECTURE.md`.

## Do not

- Do not commit secrets, `.env` files, production `google-services.json`, or keystores.
- Do not edit migrations that have run in staging or production. Add a new one.
- Do not add features listed as out of scope in `PRD.md` without asking.
- Do not bypass the audit log, the stock ledger, or offline-first behavior "just this once".

## When unsure

Ask the owner. Open questions are listed at the bottom of `PRD.md`.
