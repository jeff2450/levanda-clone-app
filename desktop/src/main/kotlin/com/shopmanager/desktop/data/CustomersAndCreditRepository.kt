package com.shopmanager.desktop.data

import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.shared.model.CreditEntry
import com.shopmanager.shared.model.CreditEntryType
import com.shopmanager.shared.model.Customer
import com.shopmanager.shared.model.CustomerStatementRow
import com.shopmanager.shared.model.PaymentMethod
import com.shopmanager.shared.util.UuidV7
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.datetime.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.sql.Connection

class CustomersAndCreditRepository(private val db: DesktopDatabase) {
    private val json = Json { encodeDefaults = true }

    fun observeCustomers(shopId: Long): Flow<List<Customer>> =
        db.dataVersion
            .map { getCustomers(shopId) }
            .onStart { emit(getCustomers(shopId)) }

    suspend fun getCustomers(shopId: Long): List<Customer> = db.query { conn ->
        loadCustomers(conn, shopId)
    }

    suspend fun getCustomerStatement(shopId: Long, customerId: String): List<CustomerStatementRow> = db.query { conn ->
        val rows = mutableListOf<CustomerStatementRow>()
        var running = 0L
        conn.prepareStatement(
            "SELECT * FROM credit_entries WHERE shop_id = ? AND customer_id = ? ORDER BY created_at ASC, id ASC"
        ).use { ps ->
            ps.setLong(1, shopId)
            ps.setString(2, customerId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val amount = rs.getLong("amount")
                    running += amount
                    val entryType = when (rs.getString("entry_type")) {
                        "payment" -> CreditEntryType.PAYMENT
                        "adjustment" -> CreditEntryType.ADJUSTMENT
                        else -> CreditEntryType.CHARGE
                    }
                    rows += CustomerStatementRow(
                        entry = CreditEntry(
                            id = rs.getString("id"),
                            shopId = rs.getLong("shop_id"),
                            customerId = rs.getString("customer_id"),
                            entryType = entryType,
                            amount = amount,
                            saleId = rs.getString("sale_id"),
                            paymentId = rs.getString("payment_id"),
                            reason = rs.getString("reason"),
                            createdAt = rs.getString("created_at"),
                        ),
                        runningBalanceTzs = running,
                    )
                }
            }
        }
        rows
    }

    suspend fun createCustomer(shopId: Long, name: String, phone: String?, notes: String?): Customer {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Customer name is required." }

        val id = UuidV7.generate()
        val now = Clock.System.now().toString()
        val customer = Customer(
            id = id,
            shopId = shopId,
            name = trimmed,
            phone = phone?.trim()?.takeIf { it.isNotEmpty() },
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            active = true,
            balance = 0L,
        )

        val payload = buildJsonObject {
            put("name", customer.name)
            if (customer.phone != null) put("phone", customer.phone)
            if (customer.notes != null) put("notes", customer.notes)
            put("active", true)
        }

        db.inTransaction(notifyChange = true) { conn ->
            upsertCustomerInConn(conn, customer, now)
            CatalogAndStockRepository.enqueueOutbox(
                conn = conn,
                mutationId = UuidV7.generate(),
                shopId = shopId,
                entityType = "customer",
                entityId = id,
                action = "upsert",
                payloadJson = json.encodeToString(payload),
                createdAt = now,
            )
        }
        return customer
    }

    suspend fun recordCreditPayment(
        shopId: Long,
        userId: Long,
        customerId: String,
        method: PaymentMethod,
        provider: String?,
        amountTzs: Long,
        reason: String,
    ) {
        require(amountTzs > 0L) { "Payment amount must be positive." }
        require(method == PaymentMethod.CASH || method == PaymentMethod.MOBILE_MONEY) {
            "Credit payment must be Cash or Mobile Money."
        }

        val entryId = UuidV7.generate()
        val paymentId = UuidV7.generate()
        val now = Clock.System.now().toString()
        val cleanProvider = provider?.trim()?.takeIf { method == PaymentMethod.MOBILE_MONEY && it.isNotEmpty() }
        val cleanReason = reason.trim().ifBlank { "Credit payment" }

        val payload = buildJsonObject {
            put("customer_id", customerId)
            put("payment_id", paymentId)
            put("method", if (method == PaymentMethod.MOBILE_MONEY) "mobile_money" else "cash")
            if (cleanProvider != null) put("provider", cleanProvider)
            put("amount", amountTzs)
            put("reason", cleanReason)
            put("paid_at", now)
        }

        db.inTransaction(notifyChange = true) { conn ->
            conn.prepareStatement(
                """
                INSERT INTO payments (id, shop_id, sale_id, customer_id, method, provider, amount, paid_at)
                VALUES (?, ?, NULL, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, paymentId)
                ps.setLong(2, shopId)
                ps.setString(3, customerId)
                ps.setString(4, if (method == PaymentMethod.MOBILE_MONEY) "mobile_money" else "cash")
                ps.setString(5, cleanProvider)
                ps.setLong(6, amountTzs)
                ps.setString(7, now)
                ps.executeUpdate()
            }

            insertCreditEntryInConn(
                conn = conn,
                id = entryId,
                shopId = shopId,
                customerId = customerId,
                entryType = "payment",
                amount = -amountTzs,
                saleId = null,
                paymentId = paymentId,
                reason = cleanReason,
                createdBy = userId,
                createdAt = now,
            )

            CatalogAndStockRepository.insertLocalAuditLog(
                conn = conn,
                shopId = shopId,
                userId = userId,
                action = "credit_payment_recorded",
                entityType = "customer",
                entityId = customerId,
                detailsJson = json.encodeToString(payload),
                createdAt = now,
            )

            CatalogAndStockRepository.enqueueOutbox(
                conn = conn,
                mutationId = UuidV7.generate(),
                shopId = shopId,
                entityType = "credit_payment",
                entityId = entryId,
                action = "upsert",
                payloadJson = json.encodeToString(payload),
                createdAt = now,
            )
        }
    }

    suspend fun upsertCustomersFromSync(customers: List<Customer>) {
        if (customers.isEmpty()) return
        val now = Clock.System.now().toString()
        db.inTransaction(notifyChange = true) { conn ->
            for (c in customers) {
                upsertCustomerInConn(conn, c, now)
            }
        }
    }

    suspend fun seedDemoCustomerIfEmpty(shopId: Long) {
        if (getCustomers(shopId).isNotEmpty()) return
        val now = Clock.System.now().toString()
        val demo = Customer(
            id = UuidV7.generate(),
            shopId = shopId,
            name = "Juma Builders Ltd",
            phone = "+255712000111",
            notes = "Regular contractor",
            active = true,
            balance = 0L,
        )
        db.inTransaction(notifyChange = true) { conn ->
            upsertCustomerInConn(conn, demo, now)
        }
    }

    companion object {
        fun loadCustomers(conn: Connection, shopId: Long): List<Customer> {
            val balances = mutableMapOf<String, Long>()
            conn.prepareStatement(
                "SELECT customer_id, COALESCE(SUM(amount), 0) AS bal FROM credit_entries WHERE shop_id = ? GROUP BY customer_id"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        balances[rs.getString("customer_id")] = rs.getLong("bal")
                    }
                }
            }

            val list = mutableListOf<Customer>()
            conn.prepareStatement(
                "SELECT * FROM customers WHERE shop_id = ? AND active = 1 ORDER BY name"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val id = rs.getString("id")
                        list += Customer(
                            id = id,
                            shopId = rs.getLong("shop_id"),
                            name = rs.getString("name"),
                            phone = rs.getString("phone"),
                            notes = rs.getString("notes"),
                            active = rs.getInt("active") == 1,
                            balance = balances[id] ?: 0L,
                        )
                    }
                }
            }
            return list
        }

        fun upsertCustomerInConn(conn: Connection, customer: Customer, updatedAt: String) {
            conn.prepareStatement(
                """
                INSERT INTO customers (id, shop_id, name, phone, notes, active, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    phone = excluded.phone,
                    notes = excluded.notes,
                    active = excluded.active,
                    updated_at = excluded.updated_at
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, customer.id)
                ps.setLong(2, customer.shopId)
                ps.setString(3, customer.name)
                ps.setString(4, customer.phone)
                ps.setString(5, customer.notes)
                ps.setInt(6, if (customer.active) 1 else 0)
                ps.setString(7, updatedAt)
                ps.executeUpdate()
            }
        }

        fun insertCreditEntryInConn(
            conn: Connection,
            id: String,
            shopId: Long,
            customerId: String,
            entryType: String,
            amount: Long,
            saleId: String?,
            paymentId: String?,
            reason: String?,
            createdBy: Long,
            createdAt: String,
        ) {
            conn.prepareStatement(
                """
                INSERT OR IGNORE INTO credit_entries (
                    id, shop_id, customer_id, entry_type, amount, sale_id, payment_id, reason, created_by, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, id)
                ps.setLong(2, shopId)
                ps.setString(3, customerId)
                ps.setString(4, entryType)
                ps.setLong(5, amount)
                ps.setString(6, saleId)
                ps.setString(7, paymentId)
                ps.setString(8, reason)
                ps.setLong(9, createdBy)
                ps.setString(10, createdAt)
                ps.executeUpdate()
            }
        }
    }
}
