package com.shopmanager.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ShopType {
    @SerialName("hardware") HARDWARE,
    @SerialName("pharmacy") PHARMACY,
}

@Serializable
enum class ShopRole {
    @SerialName("owner") OWNER,
    @SerialName("manager") MANAGER,
    @SerialName("cashier") CASHIER,
    @SerialName("pharmacist") PHARMACIST;

    fun canManageCatalog(): Boolean = this == OWNER || this == MANAGER || this == PHARMACIST
    fun canManageStock(): Boolean = this == OWNER || this == MANAGER || this == PHARMACIST
    fun canGiveDiscount(): Boolean = this == OWNER || this == MANAGER
    fun canVoidSale(): Boolean = this == OWNER || this == MANAGER
    fun canRecordCreditPayment(): Boolean = true
    fun canRecordExpense(): Boolean = this == OWNER || this == MANAGER || this == PHARMACIST
    fun canViewReports(): Boolean = this == OWNER || this == MANAGER
    fun canDispenseRestricted(): Boolean = this == OWNER || this == PHARMACIST
}

@Serializable
enum class PriceTier {
    @SerialName("retail") RETAIL,
    @SerialName("wholesale") WHOLESALE,
}

@Serializable
data class Shop(
    val id: Long,
    val code: String,
    val name: String,
    @SerialName("shop_type") val shopType: ShopType,
    @SerialName("allow_negative_stock") val allowNegativeStock: Boolean = false,
    val timezone: String = "Africa/Dar_es_Salaam",
    @SerialName("last_sync_at") val lastSyncAt: String? = null,
    val active: Boolean = true,
    val role: ShopRole? = null,
)

@Serializable
data class Category(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    val name: String,
    val active: Boolean = true,
)

@Serializable
data class ProductUnit(
    val id: String,
    @SerialName("unit_name") val unitName: String,
    @SerialName("conversion_factor") val conversionFactor: String,
    @SerialName("retail_price") val retailPrice: Long? = null,
    @SerialName("wholesale_price") val wholesalePrice: Long? = null,
    @SerialName("is_default_sell_unit") val isDefaultSellUnit: Boolean = false,
)

@Serializable
data class Product(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("category_id") val categoryId: String? = null,
    val name: String,
    val sku: String,
    val barcode: String? = null,
    @SerialName("base_unit") val baseUnit: String,
    @SerialName("cost_price") val costPrice: Long,
    @SerialName("retail_price") val retailPrice: Long,
    @SerialName("wholesale_price") val wholesalePrice: Long,
    @SerialName("low_stock_threshold") val lowStockThreshold: String = "0.000",
    @SerialName("is_prescription_only") val isPrescriptionOnly: Boolean = false,
    @SerialName("is_controlled") val isControlled: Boolean = false,
    val active: Boolean = true,
    val units: List<ProductUnit> = emptyList(),
)
