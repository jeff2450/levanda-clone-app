# CLAUDE.md

@AGENTS.md
@ARCHITECTURE-ESSENTIALS.md

Everything in `AGENTS.md` applies here. The notes below are specific to working with AI coding agents in this repository.

## Context

- The owner is building this for their own shops in Tanzania (building materials/hardware and pharmacy). Currency is `TZS` (integer), timezone is `Africa/Dar_es_Salaam`.
- Staff use an offline-first Windows Compose Desktop app (`/desktop`) backed by `/shared` (KMP) and local SQLite. The owner uses the Android app (`/android`).
- Full detail is in `PRD.md` and `ARCHITECTURE.md`. Open them when `ARCHITECTURE-ESSENTIALS.md` does not answer the question.

## How to work

- Plan first for anything that touches sales, stock, credit, sync, or permissions. State the plan briefly, then implement.
- Write tests before or alongside code for money, stock, credit, FEFO, and sync logic.
- Run `php artisan test` and `./vendor/bin/pint --test` in `/backend` before finishing backend work.
- Run `./gradlew :shared:allTests :desktop:test :android:test lint` from the repository root before finishing Kotlin work.
- Prefer editing existing files over creating unnecessary new ones. Follow the patterns already in the codebase.
- Keep responses and commit messages short and concrete.

## Build order

Follow the release plan in `PRD.md`:
1. **v0.1:** Backend (`/backend`), auth, shops/devices, products & units, sync API skeleton, and `/shared` + `/desktop` + `/android` Gradle skeleton
2. **v0.2:** Desktop app: local SQLite, cashier screen, stock-in, offline sales, background sync
3. **v0.3:** Customers and credit, expenses, daily reports, Windows `.msi` installer
4. **v0.4:** Android owner app with daily summary and FCM alert notifications
5. **v0.5:** Pharmacy module (batches, expiry, FEFO, restricted-item dispensing log)
6. **v1.0:** Multi-shop polish, audit log, exports, backups, hardening

Do not start a later phase until the earlier one works end to end.

## Safety checks before finishing any change

- Does every new query and sync batch respect `shop_id` scoping?
- Is there a policy check on every new endpoint (and local permission check on desktop)?
- Are money values integers in TZS and quantities `decimal(12,3)`?
- Does any stock change go through `stock_movements` in a transaction?
- Is a retry / duplicate sync push of this request idempotent by UUIDv7?
- Is a sensitive action written to `audit_logs`?

## Things to ask the owner rather than guess

- Which shops and products to seed for testing.
- Receipt format and printer/scanner models when chosen.
- Notification thresholds (what counts as a large sale).
- Whether negative stock is allowed in a given shop.
- Whether managers may edit prices or only the owner.
