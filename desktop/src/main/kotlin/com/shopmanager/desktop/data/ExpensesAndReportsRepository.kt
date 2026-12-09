package com.shopmanager.desktop.data

import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.shared.domain.PricingCalculator
import com.shopmanager.shared.model.CashierTotal
import com.shopmanager.shared.model.DailyReport
import com.shopmanager.shared.model.Expense
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.util.UuidV7
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.DateTimeUnit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.sql.Connection
import kotlin.math.abs
import kotlin.math.roundToLong

class ExpensesAndReportsRepository(private val db: DesktopDatabase) {
    private val json = Json { encodeDefaults = true }

    fun observeExpenses(shopId: Long): Flow<List<Expense>> =
        db.dataVersion
            .map { getExpenses(shopId) }
            .onStart { emit(getExpenses(shopId)) }

    suspend fun getExpenses(shopId: Long): List<Expense> = db.query { conn ->
        val list = mutableListOf<Expense>()
        conn.prepareStatement(
            "SELECT * FROM expenses WHERE shop_id = ? ORDER BY spent_at DESC LIMIT 100"
        ).use { ps ->
            ps.setLong(1, shopId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    list += Expense(
                        id = rs.getString("id"),
                        shopId = rs.getLong("shop_id"),
                        category = rs.getString("category"),
                        amount = rs.getLong("amount"),
                        note = rs.getString("note"),
                        spentAt = rs.getString("spent_at"),
                    )
                }
            }
        }
        list
    }

    suspend fun recordExpense(
        shopId: Long,
        userId: Long,
        role: ShopRole,
        category: String,
        amountTzs: Long,
        note: String?,
    ): Expense {
        require(role.canRecordExpense()) { "Role $role is not authorized to record expenses." }
        val cleanCategory = category.trim()
        require(cleanCategory.isNotEmpty()) { "Expense category is required." }
        require(amountTzs > 0L) { "Expense amount must be positive." }

        val id = UuidV7.generate()
        val now = Clock.System.now().toString()
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }

        val expense = Expense(
            id = id,
            shopId = shopId,
            category = cleanCategory,
            amount = amountTzs,
            note = cleanNote,
            spentAt = now,
        )

        val payload = buildJsonObject {
            put("category", cleanCategory)
            put("amount", amountTzs)
            if (cleanNote != null) put("note", cleanNote)
            put("spent_at", now)
        }

        db.inTransaction(notifyChange = true) { conn ->
            upsertExpenseInConn(conn, expense, userId, now)
            CatalogAndStockRepository.insertLocalAuditLog(
                conn = conn,
                shopId = shopId,
                userId = userId,
                action = "expense_recorded",
                entityType = "expense",
                entityId = id,
                detailsJson = json.encodeToString(payload),
                createdAt = now,
            )
            CatalogAndStockRepository.enqueueOutbox(
                conn = conn,
                mutationId = UuidV7.generate(),
                shopId = shopId,
                entityType = "expense",
                entityId = id,
                action = "upsert",
                payloadJson = json.encodeToString(payload),
                createdAt = now,
            )
        }

        return expense
    }

    suspend fun upsertExpensesFromSync(expenses: List<Expense>, defaultUserId: Long) {
        if (expenses.isEmpty()) return
        val now = Clock.System.now().toString()
        db.inTransaction(notifyChange = true) { conn ->
            for (expense in expenses) {
                upsertExpenseInConn(conn, expense, defaultUserId, now)
            }
        }
    }

    suspend fun computeDailyReport(shopId: Long, shopCode: String, dateYmd: String): DailyReport = db.query { conn ->
        val tz = TimeZone.of("Africa/Dar_es_Salaam")
        val date = LocalDate.parse(dateYmd)
        val startUtc = date.atStartOfDayIn(tz)
        val endUtc = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(tz)

        val sales = SalesRepository.loadSales(conn, shopId)
            .filter { sale ->
                val instant = runCatching { Instant.parse(sale.soldAt) }.getOrNull() ?: return@filter false
                instant >= startUtc && instant < endUtc
            }

        val allById = SalesRepository.loadSales(conn, shopId).associateBy { it.id }

        var grossSales = 0L
        var voidsTotal = 0L
        var cogs = 0L
        var salesCount = 0
        var voidCount = 0
        val cashierTotalsMap = mutableMapOf<Long, Pair<Long, Int>>()

        for (sale in sales) {
            val prev = cashierTotalsMap[sale.cashierId] ?: (0L to 0)
            if (sale.status == "completed") {
                grossSales += sale.totalAmount
                salesCount++
                cashierTotalsMap[sale.cashierId] = (prev.first + sale.totalAmount) to (prev.second + 1)
                for (item in sale.items) {
                    val baseQty = PricingCalculator.parseMilliUnits(item.baseQuantity).toDouble() / 1000.0
                    cogs += (baseQty * item.unitCost.toDouble()).roundToLong()
                }
            } else if (sale.status == "void_reversal") {
                voidsTotal += abs(sale.totalAmount)
                voidCount++
                cashierTotalsMap[sale.cashierId] = (prev.first + sale.totalAmount) to prev.second
                val original = sale.voidedSaleId?.let { allById[it] }
                if (original != null) {
                    for (item in original.items) {
                        val baseQty = PricingCalculator.parseMilliUnits(item.baseQuantity).toDouble() / 1000.0
                        cogs -= (baseQty * item.unitCost.toDouble()).roundToLong()
                    }
                }
            }
        }

        val netSales = grossSales - voidsTotal
        val grossProfit = netSales - cogs

        var expensesTotal = 0L
        conn.prepareStatement("SELECT amount, spent_at FROM expenses WHERE shop_id = ?").use { ps ->
            ps.setLong(1, shopId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val instant = runCatching { Instant.parse(rs.getString("spent_at")) }.getOrNull()
                    if (instant != null && instant >= startUtc && instant < endUtc) {
                        expensesTotal += rs.getLong("amount")
                    }
                }
            }
        }

        var cashCollected = 0L
        var mobileCollected = 0L
        conn.prepareStatement("SELECT method, amount, paid_at FROM payments WHERE shop_id = ?").use { ps ->
            ps.setLong(1, shopId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val instant = runCatching { Instant.parse(rs.getString("paid_at")) }.getOrNull()
                    if (instant != null && instant >= startUtc && instant < endUtc) {
                        when (rs.getString("method")) {
                            "cash" -> cashCollected += rs.getLong("amount")
                            "mobile_money" -> mobileCollected += rs.getLong("amount")
                        }
                    }
                }
            }
        }

        var creditGiven = 0L
        var creditCollected = 0L
        conn.prepareStatement("SELECT entry_type, amount, created_at FROM credit_entries WHERE shop_id = ?").use { ps ->
            ps.setLong(1, shopId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val instant = runCatching { Instant.parse(rs.getString("created_at")) }.getOrNull()
                    if (instant != null && instant >= startUtc && instant < endUtc) {
                        when (rs.getString("entry_type")) {
                            "charge", "adjustment" -> creditGiven += rs.getLong("amount")
                            "payment" -> creditCollected += abs(rs.getLong("amount"))
                        }
                    }
                }
            }
        }

        DailyReport(
            shopId = shopId,
            shopCode = shopCode,
            date = dateYmd,
            timezone = "Africa/Dar_es_Salaam",
            grossSales = grossSales,
            voidsTotal = voidsTotal,
            netSales = netSales,
            cogs = cogs,
            grossProfit = grossProfit,
            expensesTotal = expensesTotal,
            netProfit = grossProfit - expensesTotal,
            cashCollected = cashCollected,
            mobileMoneyCollected = mobileCollected,
            creditGiven = creditGiven,
            creditCollected = creditCollected,
            salesCount = salesCount,
            voidCount = voidCount,
            cashierTotals = cashierTotalsMap.entries.map { (id, pair) ->
                CashierTotal(
                    cashierId = id,
                    cashierName = "Staff #$id",
                    netSales = pair.first,
                    salesCount = pair.second,
                )
            },
        )
    }

    companion object {
        fun upsertExpenseInConn(conn: Connection, expense: Expense, userId: Long, createdAt: String) {
            conn.prepareStatement(
                """
                INSERT OR IGNORE INTO expenses (id, shop_id, category, amount, note, spent_at, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, expense.id)
                ps.setLong(2, expense.shopId)
                ps.setString(3, expense.category)
                ps.setLong(4, expense.amount)
                ps.setString(5, expense.note)
                ps.setString(6, expense.spentAt)
                ps.setLong(7, userId)
                ps.setString(8, createdAt)
                ps.executeUpdate()
            }
        }
    }
}
