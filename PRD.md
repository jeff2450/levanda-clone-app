# Product Requirements Document: Shop Manager (working name)

## 1. Overview

A point-of-sale and shop-management system for the owner's own shops: a building-materials and hardware business (plumbing, electrical, tools, finishing items) and a pharmacy.

Staff do all daily work (sales, stock, credit collection) in a **Windows desktop app that works without internet** and syncs when a connection is available. The owner monitors the business from an **Android app** that receives push notifications, including a daily sales summary.

## 2. Goals

- Replace paper books and spreadsheets with one accurate record of sales, stock and credit.
- Keep every shop selling when the internet drops (connectivity is only moderate).
- Give the owner visibility into every shop without being physically present.
- Catch stock-outs, expiring medicines, unusual activity and unpaid credit early.
- Ship a small first version that the shops can actually use.

## 3. Non-goals (v1)

- Accounting, payroll, tax filing.
- Full supplier and purchase-order management (stock-in only, with an optional supplier name).
- Mobile-money API integration (payments are recorded by provider, manually).
- Multi-tenant or SaaS features (this is for the owner's own shops).
- Browser-based staff client.
- Thermal-printer and barcode-scanner specific integrations (planned later; see 6.4).

## 4. Users and roles

| Role | Platform | Can do |
|------|----------|--------|
| Owner | Android + desktop | Everything, all shops, reports, settings, users |
| Manager | Desktop | Assigned shops: stock, prices, reports, voids |
| Cashier | Desktop | Record sales, take credit payments, own shift totals |
| Pharmacist | Desktop | Cashier rights plus batch/expiry management and dispensing of restricted medicines in pharmacy shops |

## 5. Platforms

- **Desktop app (Windows installer):** Kotlin + Compose Desktop, local SQLite database, offline-first.
- **Android owner app:** Kotlin + Jetpack Compose, push notifications and dashboards.
- **Backend (Laravel + MySQL):** API only; central source of truth and sync hub.

## 6. Functional requirements

### 6.1 Products, units and pricing
- Products with name, SKU, barcode (optional), category, unit, cost price and prices.
- **Units of measure and conversions:** for example cement by the bag, pipes by the piece or metre, cable by the metre or roll, nails by the kg or box. A product can have a base unit and sellable units with conversion factors.
- **Fractional quantities** (for example 2.5 metres).
- **Price tiers:** retail and wholesale (contractors), selectable per sale.
- Activate and deactivate products; never delete.

### 6.2 Pharmacy features (enabled per shop)
- Batch number and expiry date recorded on every stock-in.
- Sell oldest-expiry batch first (FEFO); block selling expired batches.
- Near-expiry alerts at configurable windows (for example 90, 60 and 30 days).
- Prescription-only and controlled flags on products; optional patient and prescriber notes on those sales.
- Dispensing log for restricted items.
- Pharmacist role for these actions.

### 6.3 Stock
- Stock quantity per shop per product (and per batch in pharmacy).
- Stock-in and stock adjustment, each with a reason and a ledger entry.
- Low-stock threshold per product.
- Stock counts (stocktake) with variance report.
- Transfer between shops (later phase).

### 6.4 Sales (cashier screen)
- Search by name, SKU or barcode. USB barcode scanners act like a keyboard, so scanning works through the same search box once scanners are bought.
- Cart, quantity edits, discounts (permission-controlled), retail or wholesale pricing.
- Payments: cash, mobile money (by provider), credit, and split payments.
- Receipts via the system print dialog or PDF in v1; thermal receipt printing later once a printer is chosen.
- Void and refund with a mandatory reason, fully logged.
- **Works fully offline.**

### 6.5 Customers and credit
- Customer records with name and phone (contractors and regulars often buy on credit).
- Credit sales, deposits and credit payments with a ledger per customer.
- Customer statement and an overdue list.

### 6.6 Expenses
- Record shop expenses with category and note.

### 6.7 Reports
- Daily, weekly, monthly sales per shop and combined.
- Profit (sales minus cost of goods minus expenses).
- Best and slowest sellers, stock on hand, stock value, credit outstanding.
- Pharmacy: expiring stock and dispensing log.
- Per-cashier totals and shift summary.
- Export to PDF and Excel.

### 6.8 Multi-shop
- Every record belongs to a shop; users are assigned to shops.
- Owner can view one shop or all shops combined.

### 6.9 Offline and sync
- All daily work (sales, stock-in, credit payments, expenses) works with no internet.
- Data syncs automatically in the background when online; the app always shows sync status and time of last sync.
- Receipt numbers never collide between shops or computers, even when offline.
- Several computers in the same shop sync through the server and end up with the same stock totals.

### 6.10 Owner notifications (Android push)
- **Daily sales summary per shop** (time configurable) with sales, profit, credit given and stock alerts. This is the primary notification.
- Optional, individually switchable: low stock, near-expiry (pharmacy), credit given or paid, voids, refunds, price changes, stock adjustments, large sale (off by default).
- Notifications arrive when a shop's data syncs. The owner app shows when each shop last synced so a quiet shop is not mistaken for a slow day.

### 6.11 Security and audit
- Role-based permissions on every action.
- Audit log of sensitive actions (who, what, when, old and new values).
- Sales, payments and stock history are never hard-deleted.

## 7. Non-functional requirements

- Currency: Tanzanian shillings (TZS), whole integers. Quantities support up to three decimals.
- Timezone: Africa/Dar_es_Salaam.
- Language: English first; Swahili labels later.
- Cashier screen responds in under 300 ms for search and add-to-cart, with no network dependence.
- Backend on a VPS with daily database backups; desktop app supports a local backup export.
- A new cashier should learn the sales screen in under 15 minutes.

## 8. Success metrics

- All sales in the shops are recorded in the system within 30 days of launch.
- Stock counts match physical counts within an agreed tolerance.
- No lost sale during an internet outage.
- Daily summary reaches the owner every day each shop is online.
- Pharmacy has zero sales from expired batches.

## 9. Release plan

1. **v0.1:** Backend, auth, products and units, sync API skeleton.
2. **v0.2:** Desktop app: local database, cashier screen, stock-in, offline sales, sync.
3. **v0.3:** Customers and credit, expenses, daily reports, Windows installer.
4. **v0.4:** Android owner app with daily summary and alert notifications.
5. **v0.5:** Pharmacy module (batches, expiry, FEFO, restricted-item log).
6. **v1.0:** Multi-shop polish, audit log, exports, backups, staff training.
7. **Later:** Barcode scanner and thermal printer integration, shop-to-shop transfers, Swahili, mobile-money integration, auto-update for the desktop app.

## 10. Open questions

- How many shops and how many computers per shop at launch? (Assumed: at least two shops, one computer each, designed for more.)
- Which Windows version do the shop PCs run?
- Which receipt printer, when one is chosen?
- Which barcode scanner, when one is chosen?
- What record-keeping does the pharmacy need for restricted medicines under local regulations? Confirm with the pharmacist.
- Who may change prices: owner only, or managers too?
