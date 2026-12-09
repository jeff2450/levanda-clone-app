package com.shopmanager.desktop.data

import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.shared.model.BatchItem
import com.shopmanager.shared.model.Customer
import com.shopmanager.shared.model.Expense
import com.shopmanager.shared.model.Product
import com.shopmanager.shared.model.ShopType
import com.shopmanager.shared.model.SyncStatusState
import com.shopmanager.shared.network.SyncTransport
import com.shopmanager.shared.sync.SyncMutation
import com.shopmanager.shared.sync.SyncPushRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.datetime.Clock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

class SyncRepository(
    private val db: DesktopDatabase,
    private val transport: SyncTransport,
    private val catalogRepo: CatalogAndStockRepository,
    private val customersRepo: CustomersAndCreditRepository? = null,
    private val expensesRepo: ExpensesAndReportsRepository? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observePendingCount(shopId: Long): Flow<Int> =
        db.dataVersion
            .map { countPending(shopId) }
            .onStart { emit(countPending(shopId)) }

    suspend fun countPending(shopId: Long): Int = db.query { conn ->
        conn.prepareStatement(
            "SELECT COUNT(*) FROM sync_outbox WHERE shop_id = ? AND status = 'pending'"
        ).use { ps ->
            ps.setLong(1, shopId)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    suspend fun syncNow(): SyncStatusState {
        val session = db.query { SessionRepository.readSession(it) }
            ?: return SyncStatusState(isOnline = false, pendingOutboxCount = 0)

        if (session.token.isBlank() || session.baseUrl.isBlank()) {
            val pending = countPending(session.shopId)
            return SyncStatusState(
                isOnline = false,
                pendingOutboxCount = pending,
                lastSyncAtIso = session.lastSyncAt,
                lastError = "Offline mode (not signed in to server)",
            )
        }

        return try {
            // 1. Push pending outbox mutations
            val pendingMutations = db.query { conn ->
                val list = mutableListOf<SyncMutation>()
                conn.prepareStatement(
                    "SELECT id, entity_type, entity_id, action, payload_json FROM sync_outbox WHERE shop_id = ? AND status = 'pending' ORDER BY created_at LIMIT 100"
                ).use { ps ->
                    ps.setLong(1, session.shopId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            list += SyncMutation(
                                id = rs.getString("id"),
                                entityType = rs.getString("entity_type"),
                                entityId = rs.getString("entity_id"),
                                action = rs.getString("action"),
                                payload = json.parseToJsonElement(rs.getString("payload_json")).jsonObject,
                            )
                        }
                    }
                }
                list
            }

            if (pendingMutations.isNotEmpty()) {
                val pushRes = transport.pushSync(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    request = SyncPushRequest(
                        shopId = session.shopId,
                        deviceCode = session.deviceCode,
                        mutations = pendingMutations,
                    ),
                )

                val syncedIds = (pushRes.accepted + pushRes.duplicates).toSet()
                val rejectedById = pushRes.rejected.associate { it.id to it.reason }
                val now = Clock.System.now().toString()

                db.inTransaction(notifyChange = true) { conn ->
                    for (mut in pendingMutations) {
                        if (mut.id in syncedIds) {
                            conn.prepareStatement(
                                "UPDATE sync_outbox SET status = 'synced', synced_at = ?, error_message = NULL WHERE id = ?"
                            ).use { ps ->
                                ps.setString(1, now)
                                ps.setString(2, mut.id)
                                ps.executeUpdate()
                            }
                            if (mut.entityType == "sale" || mut.entityType == "sale_void") {
                                conn.prepareStatement("UPDATE sales SET synced = 1 WHERE id = ?").use { ps ->
                                    ps.setString(1, mut.entityId)
                                    ps.executeUpdate()
                                }
                            }
                        } else if (mut.id in rejectedById) {
                            conn.prepareStatement(
                                "UPDATE sync_outbox SET status = 'failed', error_message = ? WHERE id = ?"
                            ).use { ps ->
                                ps.setString(1, rejectedById[mut.id])
                                ps.setString(2, mut.id)
                                ps.executeUpdate()
                            }
                        }
                    }
                }
            }

            // 2. Initial catalog, stock, customer, and expense snapshot when cursor == 0
            var cursor = session.lastCursor
            if (cursor == 0L) {
                val remoteProducts = transport.fetchProducts(session.baseUrl, session.token, session.shopId)
                catalogRepo.upsertProductsFromSync(remoteProducts)
                val remoteStock = transport.fetchStockLevels(session.baseUrl, session.token, session.shopId)
                for (level in remoteStock) {
                    catalogRepo.upsertStockLevelFromSync(session.shopId, level.id, level.productId, level.batchId, level.quantity)
                }
                if (session.shopType == ShopType.PHARMACY) {
                    val remoteBatches = transport.fetchBatches(session.baseUrl, session.token, session.shopId)
                    catalogRepo.upsertBatchesFromSync(remoteBatches)
                }
                if (customersRepo != null) {
                    val remoteCustomers = transport.fetchCustomers(session.baseUrl, session.token, session.shopId)
                    customersRepo.upsertCustomersFromSync(remoteCustomers)
                }
                if (expensesRepo != null) {
                    val remoteExpenses = transport.fetchExpenses(session.baseUrl, session.token, session.shopId)
                    expensesRepo.upsertExpensesFromSync(remoteExpenses, session.userId)
                }
            }

            // 3. Incremental cursor pull
            val remainingPending = countPending(session.shopId)
            do {
                val pullRes = transport.pullSync(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    shopId = session.shopId,
                    cursor = cursor,
                    deviceCode = session.deviceCode,
                )

                for (change in pullRes.changes) {
                    applyPulledChange(
                        shopId = session.shopId,
                        defaultUserId = session.userId,
                        entityType = change.entityType,
                        payload = change.payload,
                        allowStockOverwrite = remainingPending == 0,
                    )
                }
                cursor = pullRes.cursor
            } while (pullRes.hasMore)

            val syncedAt = Clock.System.now().toString()
            db.inTransaction(notifyChange = true) { conn ->
                conn.prepareStatement(
                    "UPDATE local_session SET last_cursor = ?, last_sync_at = ? WHERE id = 1"
                ).use { ps ->
                    ps.setLong(1, cursor)
                    ps.setString(2, syncedAt)
                    ps.executeUpdate()
                }
            }

            SyncStatusState(
                isOnline = true,
                isSyncing = false,
                pendingOutboxCount = countPending(session.shopId),
                lastSyncAtIso = syncedAt,
                lastError = null,
            )
        } catch (t: Throwable) {
            SyncStatusState(
                isOnline = false,
                isSyncing = false,
                pendingOutboxCount = countPending(session.shopId),
                lastSyncAtIso = session.lastSyncAt,
                lastError = t.message ?: "Sync failed",
            )
        }
    }

    private suspend fun applyPulledChange(
        shopId: Long,
        defaultUserId: Long,
        entityType: String,
        payload: JsonObject,
        allowStockOverwrite: Boolean,
    ) {
        when (entityType) {
            "product" -> {
                val product = json.decodeFromJsonElement(Product.serializer(), payload)
                catalogRepo.upsertProductsFromSync(listOf(product))
            }
            "stock_level" -> if (allowStockOverwrite) {
                val id = payload["id"]?.jsonPrimitive?.content ?: return
                val productId = payload["product_id"]?.jsonPrimitive?.content ?: return
                val quantity = payload["quantity"]?.jsonPrimitive?.content ?: return
                val batchId = payload["batch_id"]?.jsonPrimitive?.content
                catalogRepo.upsertStockLevelFromSync(shopId, id, productId, batchId, quantity)
            }
            "batch" -> {
                val batch = json.decodeFromJsonElement(BatchItem.serializer(), payload)
                catalogRepo.upsertBatchesFromSync(listOf(batch))
            }
            "customer" -> if (customersRepo != null) {
                val customer = json.decodeFromJsonElement(Customer.serializer(), payload)
                customersRepo.upsertCustomersFromSync(listOf(customer))
            }
            "credit_entry" -> {
                val id = payload["id"]?.jsonPrimitive?.content ?: return
                val customerId = payload["customer_id"]?.jsonPrimitive?.content ?: return
                val entryType = payload["entry_type"]?.jsonPrimitive?.content ?: return
                val amount = payload["amount"]?.jsonPrimitive?.longOrNull ?: return
                val createdAt = payload["created_at"]?.jsonPrimitive?.content ?: Clock.System.now().toString()
                db.inTransaction(notifyChange = true) { conn ->
                    CustomersAndCreditRepository.insertCreditEntryInConn(
                        conn = conn,
                        id = id,
                        shopId = shopId,
                        customerId = customerId,
                        entryType = entryType,
                        amount = amount,
                        saleId = payload["sale_id"]?.jsonPrimitive?.content,
                        paymentId = payload["payment_id"]?.jsonPrimitive?.content,
                        reason = payload["reason"]?.jsonPrimitive?.content,
                        createdBy = defaultUserId,
                        createdAt = createdAt,
                    )
                }
            }
            "expense" -> if (expensesRepo != null) {
                val expense = json.decodeFromJsonElement(Expense.serializer(), payload)
                expensesRepo.upsertExpensesFromSync(listOf(expense), defaultUserId)
            }
        }
    }
}
