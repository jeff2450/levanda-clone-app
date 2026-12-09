package com.shopmanager.desktop.db

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Local SQLite database with numbered migrations and serialized write transactions.
 */
class DesktopDatabase(private val jdbcUrl: String) : AutoCloseable {
    private val mutex = Mutex()
    private val connection: Connection
    private val _dataVersion = MutableStateFlow(0L)
    val dataVersion: StateFlow<Long> = _dataVersion.asStateFlow()

    init {
        if (jdbcUrl.startsWith("jdbc:sqlite:") && !jdbcUrl.contains(":memory:")) {
            val filePath = jdbcUrl.removePrefix("jdbc:sqlite:")
            File(filePath).parentFile?.mkdirs()
        }
        connection = DriverManager.getConnection(jdbcUrl)
        connection.createStatement().use { stmt ->
            stmt.execute("PRAGMA foreign_keys = ON;")
            stmt.execute("PRAGMA journal_mode = WAL;")
            stmt.execute("PRAGMA busy_timeout = 5000;")
        }
        runMigrations()
    }

    suspend fun <T> inTransaction(notifyChange: Boolean = false, block: (Connection) -> T): T {
        return mutex.withLock {
            connection.autoCommit = false
            try {
                val result = block(connection)
                connection.commit()
                if (notifyChange) {
                    _dataVersion.value += 1
                }
                result
            } catch (t: Throwable) {
                runCatching { connection.rollback() }
                throw t
            } finally {
                runCatching { connection.autoCommit = true }
            }
        }
    }

    suspend fun <T> query(block: (Connection) -> T): T {
        return mutex.withLock {
            block(connection)
        }
    }

    suspend fun exportBackupTo(targetFilePath: String) {
        val target = File(targetFilePath)
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()
        val escaped = target.absolutePath.replace("'", "''")
        mutex.withLock {
            connection.createStatement().use { stmt ->
                stmt.execute("VACUUM INTO '$escaped';")
            }
        }
    }

    private fun runMigrations() {
        connection.createStatement().use { stmt ->
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS schema_migrations (
                    version INTEGER PRIMARY KEY,
                    name TEXT NOT NULL,
                    applied_at TEXT NOT NULL
                );
                """.trimIndent()
            )
        }

        val applied = mutableSetOf<Int>()
        connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT version FROM schema_migrations").use { rs ->
                while (rs.next()) {
                    applied += rs.getInt("version")
                }
            }
        }

        for (migration in MIGRATIONS) {
            if (migration.version in applied) continue
            connection.autoCommit = false
            try {
                connection.createStatement().use { stmt ->
                    for (sql in migration.statements) {
                        stmt.execute(sql)
                    }
                }
                connection.prepareStatement(
                    "INSERT INTO schema_migrations (version, name, applied_at) VALUES (?, ?, ?)"
                ).use { ps ->
                    ps.setInt(1, migration.version)
                    ps.setString(2, migration.name)
                    ps.setString(3, Clock.System.now().toString())
                    ps.executeUpdate()
                }
                connection.commit()
            } catch (t: Throwable) {
                runCatching { connection.rollback() }
                throw t
            } finally {
                runCatching { connection.autoCommit = true }
            }
        }
    }

    override fun close() {
        connection.close()
    }

    private data class Migration(
        val version: Int,
        val name: String,
        val statements: List<String>,
    )

    companion object {
        fun defaultFilePath(): String {
            val home = System.getProperty("user.home")
            return File(home, ".shop-manager/shop-manager.db").absolutePath
        }

        private val MIGRATIONS = listOf(
            Migration(
                version = 1,
                name = "initial_offline_schema",
                statements = listOf(
                    """
                    CREATE TABLE IF NOT EXISTS local_session (
                        id INTEGER PRIMARY KEY CHECK (id = 1),
                        base_url TEXT NOT NULL,
                        token TEXT NOT NULL,
                        user_id INTEGER NOT NULL,
                        user_name TEXT NOT NULL,
                        shop_id INTEGER NOT NULL,
                        shop_code TEXT NOT NULL,
                        shop_name TEXT NOT NULL,
                        shop_type TEXT NOT NULL,
                        allow_negative_stock INTEGER NOT NULL DEFAULT 0,
                        role TEXT NOT NULL,
                        device_code TEXT NOT NULL,
                        last_cursor INTEGER NOT NULL DEFAULT 0,
                        last_sync_at TEXT,
                        next_receipt_seq INTEGER NOT NULL DEFAULT 1
                    );
                    """.trimIndent(),
                    """
                    CREATE TABLE IF NOT EXISTS categories (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        active INTEGER NOT NULL DEFAULT 1,
                        updated_at TEXT
                    );
                    """.trimIndent(),
                    """
                    CREATE TABLE IF NOT EXISTS products (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        category_id TEXT,
                        name TEXT NOT NULL,
                        sku TEXT NOT NULL,
                        barcode TEXT,
                        base_unit TEXT NOT NULL,
                        cost_price INTEGER NOT NULL,
                        retail_price INTEGER NOT NULL,
                        wholesale_price INTEGER NOT NULL,
                        low_stock_threshold TEXT NOT NULL DEFAULT '0.000',
                        is_prescription_only INTEGER NOT NULL DEFAULT 0,
                        is_controlled INTEGER NOT NULL DEFAULT 0,
                        active INTEGER NOT NULL DEFAULT 1,
                        updated_at TEXT
                    );
                    """.trimIndent(),
                    "CREATE INDEX IF NOT EXISTS idx_products_shop_name ON products(shop_id, name);",
                    "CREATE INDEX IF NOT EXISTS idx_products_shop_barcode ON products(shop_id, barcode);",
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_products_shop_sku ON products(shop_id, sku);",
                    """
                    CREATE TABLE IF NOT EXISTS product_units (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        product_id TEXT NOT NULL,
                        unit_name TEXT NOT NULL,
                        conversion_factor TEXT NOT NULL,
                        retail_price INTEGER,
                        wholesale_price INTEGER,
                        is_default_sell_unit INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE
                    );
                    """.trimIndent(),
                    """
                    CREATE TABLE IF NOT EXISTS stock_levels (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        product_id TEXT NOT NULL,
                        batch_id TEXT,
                        quantity_milli INTEGER NOT NULL DEFAULT 0,
                        updated_at TEXT
                    );
                    """.trimIndent(),
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_stock_levels_unique ON stock_levels(shop_id, product_id);",
                    """
                    CREATE TABLE IF NOT EXISTS stock_movements (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        product_id TEXT NOT NULL,
                        batch_id TEXT,
                        movement_type TEXT NOT NULL,
                        quantity_delta_milli INTEGER NOT NULL,
                        unit_cost INTEGER,
                        reason TEXT,
                        supplier_name TEXT,
                        reference_type TEXT,
                        reference_id TEXT,
                        created_by INTEGER NOT NULL,
                        created_at TEXT NOT NULL
                    );
                    """.trimIndent(),
                    "CREATE INDEX IF NOT EXISTS idx_stock_movements_shop_prod ON stock_movements(shop_id, product_id);",
                    """
                    CREATE TABLE IF NOT EXISTS sales (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        device_code TEXT NOT NULL,
                        cashier_id INTEGER NOT NULL,
                        receipt_number TEXT NOT NULL,
                        price_tier TEXT NOT NULL,
                        subtotal_amount INTEGER NOT NULL,
                        discount_amount INTEGER NOT NULL DEFAULT 0,
                        total_amount INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        voided_sale_id TEXT,
                        void_reason TEXT,
                        sold_at TEXT NOT NULL,
                        synced INTEGER NOT NULL DEFAULT 0
                    );
                    """.trimIndent(),
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_sales_receipt ON sales(shop_id, receipt_number);",
                    """
                    CREATE TABLE IF NOT EXISTS sale_items (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        sale_id TEXT NOT NULL,
                        product_id TEXT NOT NULL,
                        product_name TEXT NOT NULL,
                        unit_name TEXT NOT NULL,
                        quantity TEXT NOT NULL,
                        base_quantity TEXT NOT NULL,
                        unit_price INTEGER NOT NULL,
                        unit_cost INTEGER NOT NULL,
                        discount_amount INTEGER NOT NULL DEFAULT 0,
                        line_total INTEGER NOT NULL,
                        FOREIGN KEY (sale_id) REFERENCES sales(id) ON DELETE CASCADE
                    );
                    """.trimIndent(),
                    """
                    CREATE TABLE IF NOT EXISTS payments (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        sale_id TEXT NOT NULL,
                        method TEXT NOT NULL,
                        provider TEXT,
                        amount INTEGER NOT NULL,
                        paid_at TEXT NOT NULL,
                        FOREIGN KEY (sale_id) REFERENCES sales(id) ON DELETE CASCADE
                    );
                    """.trimIndent(),
                    """
                    CREATE TABLE IF NOT EXISTS local_audit_logs (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        user_id INTEGER NOT NULL,
                        action TEXT NOT NULL,
                        entity_type TEXT NOT NULL,
                        entity_id TEXT NOT NULL,
                        details_json TEXT,
                        created_at TEXT NOT NULL
                    );
                    """.trimIndent(),
                    """
                    CREATE TABLE IF NOT EXISTS sync_outbox (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        entity_type TEXT NOT NULL,
                        entity_id TEXT NOT NULL,
                        action TEXT NOT NULL,
                        payload_json TEXT NOT NULL,
                        status TEXT NOT NULL DEFAULT 'pending',
                        error_message TEXT,
                        created_at TEXT NOT NULL,
                        synced_at TEXT
                    );
                    """.trimIndent(),
                    "CREATE INDEX IF NOT EXISTS idx_sync_outbox_status ON sync_outbox(shop_id, status, created_at);",
                )
            ),
            Migration(
                version = 2,
                name = "customers_credit_and_expenses",
                statements = listOf(
                    "ALTER TABLE sales ADD COLUMN customer_id TEXT;",
                    "ALTER TABLE payments ADD COLUMN customer_id TEXT;",
                    """
                    CREATE TABLE IF NOT EXISTS customers (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        phone TEXT,
                        notes TEXT,
                        active INTEGER NOT NULL DEFAULT 1,
                        updated_at TEXT
                    );
                    """.trimIndent(),
                    "CREATE INDEX IF NOT EXISTS idx_customers_shop_name ON customers(shop_id, name);",
                    """
                    CREATE TABLE IF NOT EXISTS credit_entries (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        customer_id TEXT NOT NULL,
                        entry_type TEXT NOT NULL,
                        amount INTEGER NOT NULL,
                        sale_id TEXT,
                        payment_id TEXT,
                        reason TEXT,
                        created_by INTEGER NOT NULL,
                        created_at TEXT NOT NULL,
                        FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE CASCADE
                    );
                    """.trimIndent(),
                    "CREATE INDEX IF NOT EXISTS idx_credit_entries_cust ON credit_entries(shop_id, customer_id, created_at);",
                    """
                    CREATE TABLE IF NOT EXISTS expenses (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        category TEXT NOT NULL,
                        amount INTEGER NOT NULL,
                        note TEXT,
                        spent_at TEXT NOT NULL,
                        created_by INTEGER NOT NULL,
                        created_at TEXT NOT NULL
                    );
                    """.trimIndent(),
                    "CREATE INDEX IF NOT EXISTS idx_expenses_shop_spent ON expenses(shop_id, spent_at);",
                )
            ),
            Migration(
                version = 3,
                name = "nullable_payment_sale_id",
                statements = listOf(
                    """
                    CREATE TABLE payments_v3 (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        sale_id TEXT,
                        customer_id TEXT,
                        method TEXT NOT NULL,
                        provider TEXT,
                        amount INTEGER NOT NULL,
                        paid_at TEXT NOT NULL,
                        FOREIGN KEY (sale_id) REFERENCES sales(id) ON DELETE CASCADE
                    );
                    """.trimIndent(),
                    """
                    INSERT INTO payments_v3 (id, shop_id, sale_id, customer_id, method, provider, amount, paid_at)
                    SELECT id, shop_id, sale_id, customer_id, method, provider, amount, paid_at FROM payments;
                    """.trimIndent(),
                    "DROP TABLE payments;",
                    "ALTER TABLE payments_v3 RENAME TO payments;",
                    "CREATE INDEX IF NOT EXISTS idx_payments_shop_sale ON payments(shop_id, sale_id);",
                )
            ),
            Migration(
                version = 4,
                name = "pharmacy_batches_dispensing_and_multishop",
                statements = listOf(
                    "ALTER TABLE local_session ADD COLUMN available_shops_json TEXT NOT NULL DEFAULT '[]';",
                    "ALTER TABLE sale_items ADD COLUMN batch_id TEXT;",
                    """
                    CREATE TABLE IF NOT EXISTS batches (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        product_id TEXT NOT NULL,
                        batch_number TEXT NOT NULL,
                        expiry_date TEXT NOT NULL,
                        cost_price INTEGER NOT NULL,
                        active INTEGER NOT NULL DEFAULT 1,
                        UNIQUE(shop_id, product_id, batch_number)
                    );
                    """.trimIndent(),
                    "CREATE INDEX IF NOT EXISTS idx_batches_shop_expiry ON batches(shop_id, expiry_date);",
                    """
                    CREATE TABLE IF NOT EXISTS dispensing_logs (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        sale_id TEXT NOT NULL,
                        sale_item_id TEXT NOT NULL,
                        product_id TEXT NOT NULL,
                        product_name TEXT NOT NULL,
                        batch_id TEXT,
                        batch_number TEXT,
                        pharmacist_id INTEGER NOT NULL,
                        quantity TEXT NOT NULL,
                        patient_name TEXT,
                        prescriber_name TEXT,
                        prescription_ref TEXT,
                        notes TEXT,
                        dispensed_at TEXT NOT NULL
                    );
                    """.trimIndent(),
                    """
                    CREATE TABLE stock_levels_v4 (
                        id TEXT PRIMARY KEY,
                        shop_id INTEGER NOT NULL,
                        product_id TEXT NOT NULL,
                        batch_id TEXT,
                        batch_key TEXT NOT NULL DEFAULT '',
                        quantity_milli INTEGER NOT NULL DEFAULT 0,
                        updated_at TEXT,
                        UNIQUE(shop_id, product_id, batch_key)
                    );
                    """.trimIndent(),
                    """
                    INSERT INTO stock_levels_v4 (id, shop_id, product_id, batch_id, batch_key, quantity_milli, updated_at)
                    SELECT id, shop_id, product_id, batch_id, COALESCE(batch_id, ''), quantity_milli, updated_at FROM stock_levels;
                    """.trimIndent(),
                    "DROP TABLE stock_levels;",
                    "ALTER TABLE stock_levels_v4 RENAME TO stock_levels;",
                ),
            ),
        )
    }
}
