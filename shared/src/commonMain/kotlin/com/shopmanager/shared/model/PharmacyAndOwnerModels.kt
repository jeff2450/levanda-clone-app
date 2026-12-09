package com.shopmanager.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BatchItem(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("product_id") val productId: String,
    @SerialName("batch_number") val batchNumber: String,
    @SerialName("expiry_date") val expiryDate: String,
    @SerialName("cost_price") val costPrice: Long,
    val quantity: String = "0.000",
)

@Serializable
data class DispensingLogRecord(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("sale_id") val saleId: String,
    @SerialName("product_id") val productId: String,
    val productName: String = "",
    @SerialName("batch_id") val batchId: String? = null,
    val batchNumber: String? = null,
    @SerialName("pharmacist_id") val pharmacistId: Long,
    val quantity: String,
    @SerialName("patient_name") val patientName: String? = null,
    @SerialName("prescriber_name") val prescriberName: String? = null,
    @SerialName("prescription_ref") val prescriptionRef: String? = null,
    val notes: String? = null,
    @SerialName("dispensed_at") val dispensedAt: String,
)

@Serializable
data class OwnerCombinedSummary(
    @SerialName("net_sales") val netSales: Long,
    @SerialName("net_profit") val netProfit: Long,
    @SerialName("credit_outstanding") val creditOutstanding: Long,
    @SerialName("low_stock_count") val lowStockCount: Int,
    @SerialName("near_expiry_count") val nearExpiryCount: Int,
)

@Serializable
data class OwnerShopSummary(
    @SerialName("shop_id") val shopId: Long,
    @SerialName("shop_code") val shopCode: String,
    @SerialName("shop_name") val shopName: String,
    @SerialName("shop_type") val shopType: String,
    @SerialName("last_sync_at") val lastSyncAt: String? = null,
    @SerialName("net_sales") val netSales: Long,
    @SerialName("net_profit") val netProfit: Long,
    @SerialName("expenses_total") val expensesTotal: Long,
    @SerialName("credit_outstanding") val creditOutstanding: Long,
    @SerialName("low_stock_count") val lowStockCount: Int,
    @SerialName("near_expiry_count") val nearExpiryCount: Int,
    @SerialName("sales_count") val salesCount: Int,
)

@Serializable
data class OwnerDashboardResponse(
    val date: String,
    val timezone: String,
    val combined: OwnerCombinedSummary,
    val shops: List<OwnerShopSummary> = emptyList(),
)

@Serializable
data class OwnerNotificationItem(
    val id: String,
    @SerialName("shop_id") val shopId: Long? = null,
    val type: String,
    val title: String,
    val body: String,
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class NotificationSettings(
    @SerialName("daily_summary_enabled") val dailySummaryEnabled: Boolean = true,
    @SerialName("daily_summary_time") val dailySummaryTime: String = "20:00:00",
    @SerialName("low_stock_enabled") val lowStockEnabled: Boolean = true,
    @SerialName("near_expiry_enabled") val nearExpiryEnabled: Boolean = true,
    @SerialName("near_expiry_days") val nearExpiryDays: Int = 30,
    @SerialName("credit_alerts_enabled") val creditAlertsEnabled: Boolean = true,
    @SerialName("void_refund_enabled") val voidRefundEnabled: Boolean = true,
    @SerialName("price_change_enabled") val priceChangeEnabled: Boolean = true,
    @SerialName("stock_adjustment_enabled") val stockAdjustmentEnabled: Boolean = true,
    @SerialName("large_sale_enabled") val largeSaleEnabled: Boolean = false,
    @SerialName("large_sale_threshold") val largeSaleThreshold: Long = 500_000L,
)

@Serializable
data class DataEnvelope<T>(
    val data: T,
)

@Serializable
data class AuditLogEntry(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("user_id") val userId: Long,
    val action: String,
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    val detailsJson: String? = null,
    @SerialName("created_at") val createdAt: String,
)
