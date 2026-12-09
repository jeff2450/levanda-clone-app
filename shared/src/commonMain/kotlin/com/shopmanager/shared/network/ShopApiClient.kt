package com.shopmanager.shared.network

import com.shopmanager.shared.model.BatchItem
import com.shopmanager.shared.model.Customer
import com.shopmanager.shared.model.DataEnvelope
import com.shopmanager.shared.model.Expense
import com.shopmanager.shared.model.NotificationSettings
import com.shopmanager.shared.model.OwnerDashboardResponse
import com.shopmanager.shared.model.OwnerNotificationItem
import com.shopmanager.shared.model.Product
import com.shopmanager.shared.model.Shop
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.model.StockLevel
import com.shopmanager.shared.sync.SyncPullResponse
import com.shopmanager.shared.sync.SyncPushRequest
import com.shopmanager.shared.sync.SyncPushResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class LoginPayload(
    val login: String,
    val password: String,
    @SerialName("device_code") val deviceCode: String? = null,
    @SerialName("shop_id") val shopId: Long? = null,
)

@Serializable
data class LoginUserShop(
    val id: Long,
    val code: String,
    val name: String,
    @SerialName("shop_type") val shopType: String,
    val role: ShopRole,
)

@Serializable
data class LoginUser(
    val id: Long,
    val name: String,
    val email: String,
    val phone: String? = null,
    val shops: List<LoginUserShop> = emptyList(),
)

@Serializable
data class LoginResponse(
    val token: String,
    val user: LoginUser,
)

@Serializable
data class PaginatedResponse<T>(
    val data: List<T>,
)

class ApiException(val statusCode: Int, message: String) : Exception(message)

interface SyncTransport {
    suspend fun login(baseUrl: String, payload: LoginPayload): LoginResponse
    suspend fun fetchShops(baseUrl: String, token: String): List<Shop>
    suspend fun fetchProducts(baseUrl: String, token: String, shopId: Long): List<Product>
    suspend fun fetchStockLevels(baseUrl: String, token: String, shopId: Long): List<StockLevel>
    suspend fun fetchBatches(baseUrl: String, token: String, shopId: Long): List<BatchItem>
    suspend fun fetchCustomers(baseUrl: String, token: String, shopId: Long): List<Customer>
    suspend fun fetchExpenses(baseUrl: String, token: String, shopId: Long): List<Expense>
    suspend fun pushSync(baseUrl: String, token: String, request: SyncPushRequest): SyncPushResponse
    suspend fun pullSync(baseUrl: String, token: String, shopId: Long, cursor: Long, deviceCode: String): SyncPullResponse
}

interface OwnerTransport {
    suspend fun login(baseUrl: String, payload: LoginPayload): LoginResponse
    suspend fun fetchOwnerDashboard(baseUrl: String, token: String, shopId: Long? = null, date: String? = null): OwnerDashboardResponse
    suspend fun fetchOwnerNotifications(baseUrl: String, token: String): List<OwnerNotificationItem>
    suspend fun markNotificationRead(baseUrl: String, token: String, notificationId: String): OwnerNotificationItem
    suspend fun fetchNotificationSettings(baseUrl: String, token: String): NotificationSettings
    suspend fun updateNotificationSettings(baseUrl: String, token: String, settings: NotificationSettings): NotificationSettings
    suspend fun registerDeviceToken(baseUrl: String, token: String, fcmToken: String, deviceName: String?)
}

class ShopApiClient(engine: HttpClientEngine?) : SyncTransport, OwnerTransport {
    constructor() : this(null)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client: HttpClient = if (engine != null) {
        HttpClient(engine) {
            install(ContentNegotiation) { json(json) }
        }
    } else {
        HttpClient {
            install(ContentNegotiation) { json(json) }
        }
    }

    override suspend fun login(baseUrl: String, payload: LoginPayload): LoginResponse {
        val response = client.post("${baseUrl.trimEnd('/')}/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            setBody(payload)
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body()
    }

    override suspend fun fetchShops(baseUrl: String, token: String): List<Shop> {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/shops") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<PaginatedResponse<Shop>>().data
    }

    override suspend fun fetchProducts(baseUrl: String, token: String, shopId: Long): List<Product> {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/products") {
            parameter("shop_id", shopId)
            parameter("per_page", 500)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<PaginatedResponse<Product>>().data
    }

    override suspend fun fetchStockLevels(baseUrl: String, token: String, shopId: Long): List<StockLevel> {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/stock") {
            parameter("shop_id", shopId)
            parameter("per_page", 500)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<PaginatedResponse<StockLevel>>().data
    }

    override suspend fun fetchBatches(baseUrl: String, token: String, shopId: Long): List<BatchItem> {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/batches") {
            parameter("shop_id", shopId)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<PaginatedResponse<BatchItem>>().data
    }

    override suspend fun fetchCustomers(baseUrl: String, token: String, shopId: Long): List<Customer> {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/customers") {
            parameter("shop_id", shopId)
            parameter("per_page", 500)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<PaginatedResponse<Customer>>().data
    }

    override suspend fun fetchExpenses(baseUrl: String, token: String, shopId: Long): List<Expense> {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/expenses") {
            parameter("shop_id", shopId)
            parameter("per_page", 500)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<PaginatedResponse<Expense>>().data
    }

    override suspend fun pushSync(baseUrl: String, token: String, request: SyncPushRequest): SyncPushResponse {
        val response = client.post("${baseUrl.trimEnd('/')}/api/v1/sync/push") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            setBody(request)
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body()
    }

    override suspend fun pullSync(
        baseUrl: String,
        token: String,
        shopId: Long,
        cursor: Long,
        deviceCode: String,
    ): SyncPullResponse {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/sync/pull") {
            parameter("shop_id", shopId)
            parameter("cursor", cursor)
            parameter("device_code", deviceCode)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body()
    }

    override suspend fun fetchOwnerDashboard(
        baseUrl: String,
        token: String,
        shopId: Long?,
        date: String?,
    ): OwnerDashboardResponse {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/owner/dashboard") {
            if (shopId != null) parameter("shop_id", shopId)
            if (date != null) parameter("date", date)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body()
    }

    override suspend fun fetchOwnerNotifications(baseUrl: String, token: String): List<OwnerNotificationItem> {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/owner/notifications") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<PaginatedResponse<OwnerNotificationItem>>().data
    }

    override suspend fun markNotificationRead(
        baseUrl: String,
        token: String,
        notificationId: String,
    ): OwnerNotificationItem {
        val response = client.post("${baseUrl.trimEnd('/')}/api/v1/owner/notifications/$notificationId/read") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<DataEnvelope<OwnerNotificationItem>>().data
    }

    override suspend fun fetchNotificationSettings(baseUrl: String, token: String): NotificationSettings {
        val response = client.get("${baseUrl.trimEnd('/')}/api/v1/owner/notification-settings") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<DataEnvelope<NotificationSettings>>().data
    }

    override suspend fun updateNotificationSettings(
        baseUrl: String,
        token: String,
        settings: NotificationSettings,
    ): NotificationSettings {
        val response = client.put("${baseUrl.trimEnd('/')}/api/v1/owner/notification-settings") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            setBody(settings)
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
        return response.body<DataEnvelope<NotificationSettings>>().data
    }

    override suspend fun registerDeviceToken(
        baseUrl: String,
        token: String,
        fcmToken: String,
        deviceName: String?,
    ) {
        val response = client.post("${baseUrl.trimEnd('/')}/api/v1/owner/device-tokens") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            setBody(
                buildJsonObject {
                    put("token", fcmToken)
                    put("platform", "android")
                    if (!deviceName.isNullOrBlank()) put("device_name", deviceName)
                }
            )
        }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, response.bodyAsText())
        }
    }
}
