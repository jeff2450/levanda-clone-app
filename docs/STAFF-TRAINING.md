# Staff Quickstart & Training Guide (15-Minute Onboarding)

## 1. Daily Cashier Flow (Hardware & Pharmacy)
1. **Sign In:** Open **Shop Manager POS**, enter your email or phone and password, confirm the shop `device_code` (e.g. `POS01`), and click **Sign In & Sync**.
2. **Search or Scan:** Type a product name, SKU, or scan a barcode into the search box. Pressing `Enter` automatically adds an exact SKU/barcode match to the cart.
3. **Units & Price Tiers:** Switch between **Retail** and **Wholesale** at the top right of the search bar. For products with multiple units (e.g. `metre` vs `roll`), pick the sellable unit on the cart row and type fractional quantities (e.g. `2.5`).
4. **Payments & Credit:**
   - Default payment is **Cash** for the full total.
   - Click **+ Split Payment** to combine **Cash**, **Mobile Money** (enter provider e.g. `M-Pesa`, `Tigo Pesa`, `Airtel Money`), or **Credit** (requires selecting a customer first).
5. **Complete Sale (Works Offline):** Click **Complete Sale**. The sale is saved immediately to the local database with a unique `{shop_code}-{device_code}-{sequence}` receipt number—even with zero internet—and syncs automatically when online.

## 2. Pharmacy Staff Rules (FEFO & Restricted Medicines)
- **Stock-In:** Every pharmacy stock-in requires a **Batch Number** and **Expiry Date (`YYYY-MM-DD`)**.
- **FEFO Selling:** The system automatically sells the oldest **unexpired** batch first and blocks expired batches.
- **Prescription-Only / Controlled Items (`[Rx]` / `[Ctrl]`):** Only **Pharmacist** or **Owner** accounts can sell restricted items. Enter optional patient and prescriber notes in the cart before completing the sale; every dispensing is logged automatically.

## 3. Customer Credit Payments, Voids & End-of-Day
- **Collecting Credit:** Open the **Customers** tab, click **Collect Payment**, choose Cash or Mobile Money, and save. Customer balances are always derived from the append-only credit ledger.
- **Voids:** Managers/Owners can void a completed sale from **Sales History** with a mandatory reason. Voids never erase history—they append reversing stock, payment, and credit entries.
- **Backups & Sync:** Check the top bar to confirm `Pending: 0` and the latest sync time (`EAT`). Managers/Owners can export daily CSV reports from **Reports** and a local SQLite backup from **Audit & Backup**.
