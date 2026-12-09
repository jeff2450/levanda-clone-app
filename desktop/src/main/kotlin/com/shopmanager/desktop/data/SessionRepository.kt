package com.shopmanager.desktop.data

import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.shared.model.Shop
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.model.ShopType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.sql.Connection

data class LocalSession(
    val baseUrl: String,
    val token: String,
    val userId: Long,
    val userName: String,
    val shopId: Long,
    val shopCode: String,
    val shopName: String,
    val shopType: ShopType,
    val allowNegativeStock: Boolean,
    val role: ShopRole,
    val deviceCode: String,
    val lastCursor: Long,
    val lastSyncAt: String?,
    val nextReceiptSeq: Long,
    val availableShops: List<Shop> = emptyList(),
)

class SessionRepository(private val db: DesktopDatabase) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun observeSession(): Flow<LocalSession?> =
        db.dataVersion
            .map { getSession() }
            .onStart { emit(getSession()) }

    suspend fun getSession(): LocalSession? = db.query { conn ->
        readSession(conn)
    }

    suspend fun saveSession(session: LocalSession) {
        val shopsJson = json.encodeToString(session.availableShops)
        db.inTransaction(notifyChange = true) { conn ->
            conn.prepareStatement(
                """
                INSERT INTO local_session (
                    id, base_url, token, user_id, user_name, shop_id, shop_code, shop_name,
                    shop_type, allow_negative_stock, role, device_code, last_cursor, last_sync_at,
                    next_receipt_seq, available_shops_json
                ) VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    base_url = excluded.base_url,
                    token = excluded.token,
                    user_id = excluded.user_id,
                    user_name = excluded.user_name,
                    shop_id = excluded.shop_id,
                    shop_code = excluded.shop_code,
                    shop_name = excluded.shop_name,
                    shop_type = excluded.shop_type,
                    allow_negative_stock = excluded.allow_negative_stock,
                    role = excluded.role,
                    device_code = excluded.device_code,
                    last_cursor = excluded.last_cursor,
                    last_sync_at = excluded.last_sync_at,
                    next_receipt_seq = excluded.next_receipt_seq,
                    available_shops_json = excluded.available_shops_json
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, session.baseUrl)
                ps.setString(2, session.token)
                ps.setLong(3, session.userId)
                ps.setString(4, session.userName)
                ps.setLong(5, session.shopId)
                ps.setString(6, session.shopCode)
                ps.setString(7, session.shopName)
                ps.setString(8, session.shopType.name.lowercase())
                ps.setInt(9, if (session.allowNegativeStock) 1 else 0)
                ps.setString(10, session.role.name.lowercase())
                ps.setString(11, session.deviceCode)
                ps.setLong(12, session.lastCursor)
                ps.setString(13, session.lastSyncAt)
                ps.setLong(14, session.nextReceiptSeq)
                ps.setString(15, shopsJson)
                ps.executeUpdate()
            }
        }
    }

    suspend fun switchActiveShop(shop: Shop) {
        val current = getSession() ?: return
        val nextRole = shop.role ?: current.role
        saveSession(
            current.copy(
                shopId = shop.id,
                shopCode = shop.code,
                shopName = shop.name,
                shopType = shop.shopType,
                allowNegativeStock = shop.allowNegativeStock,
                role = nextRole,
                lastCursor = 0L,
            )
        )
    }

    suspend fun clearSession() {
        db.inTransaction(notifyChange = true) { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("DELETE FROM local_session WHERE id = 1")
            }
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun readSession(conn: Connection): LocalSession? {
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT * FROM local_session WHERE id = 1").use { rs ->
                    if (!rs.next()) return null
                    val shopsRaw = runCatching { rs.getString("available_shops_json") }.getOrNull() ?: "[]"
                    val shops = runCatching { json.decodeFromString<List<Shop>>(shopsRaw) }.getOrDefault(emptyList())
                    return LocalSession(
                        baseUrl = rs.getString("base_url"),
                        token = rs.getString("token"),
                        userId = rs.getLong("user_id"),
                        userName = rs.getString("user_name"),
                        shopId = rs.getLong("shop_id"),
                        shopCode = rs.getString("shop_code"),
                        shopName = rs.getString("shop_name"),
                        shopType = if (rs.getString("shop_type") == "pharmacy") ShopType.PHARMACY else ShopType.HARDWARE,
                        allowNegativeStock = rs.getInt("allow_negative_stock") == 1,
                        role = ShopRole.valueOf(rs.getString("role").uppercase()),
                        deviceCode = rs.getString("device_code"),
                        lastCursor = rs.getLong("last_cursor"),
                        lastSyncAt = rs.getString("last_sync_at"),
                        nextReceiptSeq = rs.getLong("next_receipt_seq"),
                        availableShops = shops,
                    )
                }
            }
        }
    }
}
