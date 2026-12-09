package com.shopmanager.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class MovementType {
    @SerialName("stock_in") STOCK_IN,
    @SerialName("sale") SALE,
    @SerialName("void") VOID,
    @SerialName("refund") REFUND,
    @SerialName("adjustment") ADJUSTMENT,
}

@Serializable
enum class PaymentMethod {
    @SerialName("cash") CASH,
    @SerialName("mobile_money") MOBILE_MONEY,
    @SerialName("credit") CREDIT,
}

@Serializable
enum class CreditEntryType {
    @SerialName("charge") CHARGE,
    @SerialName("payment") PAYMENT,
    @SerialName("adjustment") ADJUSTMENT,
}

@Serializable
data class StockLevel(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("product_id") val productId: String,
    @SerialName("batch_id") val batchId: String? = null,
    @SerialName("batch_number") val batchNumber: String? = null,
    @SerialName("expiry_date") val expiryDate: String? = null,
    @SerialName("batch_cost_price") val batchCostPrice: Long? = null,
    val quantity: String,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class DispensingLog(
    val id: String,
    @SerialName("product_id") val productId: String,
    @SerialName("batch_id") val batchId: String? = null,
    @SerialName("patient_note") val patientNote: String? = null,
    @SerialName("prescriber_note") val prescriberNote: String? = null,
)

@Serializable
data class PharmacyBatch(
    val id: String,
    @SerialName("product_id") val productId: String,
    @SerialName("product_name") val productName: String,
    @SerialName("batch_number") val batchNumber: String,
    @SerialName("expiry_date") val expiryDate: String,
    val quantity: String? = null,
)

@Serializable
data class StockMovement(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("product_id") val productId: String,
    @SerialName("batch_id") val batchId: String? = null,
    @SerialName("movement_type") val movementType: MovementType,
    @SerialName("quantity_delta") val quantityDelta: String,
    @SerialName("unit_cost") val unitCost: Long? = null,
    val reason: String? = null,
    @SerialName("supplier_name") val supplierName: String? = null,
    @SerialName("reference_type") val referenceType: String? = null,
    @SerialName("reference_id") val referenceId: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class SaleItem(
    val id: String,
    @SerialName("product_id") val productId: String,
    val productName: String = "",
    @SerialName("batch_id") val batchId: String? = null,
    @SerialName("unit_name") val unitName: String,
    val quantity: String,
    @SerialName("base_quantity") val baseQuantity: String,
    @SerialName("unit_price") val unitPrice: Long,
    @SerialName("unit_cost") val unitCost: Long,
    @SerialName("discount_amount") val discountAmount: Long = 0L,
    @SerialName("line_total") val lineTotal: Long,
)

@Serializable
data class SalePayment(
    val id: String,
    val method: PaymentMethod,
    val provider: String? = null,
    val amount: Long,
    @SerialName("paid_at") val paidAt: String,
)

@Serializable
data class SaleRecord(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("device_code") val deviceCode: String,
    @SerialName("cashier_id") val cashierId: Long,
    @SerialName("customer_id") val customerId: String? = null,
    @SerialName("receipt_number") val receiptNumber: String,
    @SerialName("price_tier") val priceTier: PriceTier,
    @SerialName("subtotal_amount") val subtotalAmount: Long,
    @SerialName("discount_amount") val discountAmount: Long,
    @SerialName("total_amount") val totalAmount: Long,
    val status: String,
    @SerialName("voided_sale_id") val voidedSaleId: String? = null,
    @SerialName("void_reason") val voidReason: String? = null,
    @SerialName("sold_at") val soldAt: String,
    val items: List<SaleItem> = emptyList(),
    val payments: List<SalePayment> = emptyList(),
    val synced: Boolean = false,
)

@Serializable
data class Customer(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    val name: String,
    val phone: String? = null,
    val notes: String? = null,
    val active: Boolean = true,
    val balance: Long = 0L,
)

@Serializable
data class CreditEntry(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    @SerialName("customer_id") val customerId: String,
    @SerialName("entry_type") val entryType: CreditEntryType,
    val amount: Long,
    @SerialName("sale_id") val saleId: String? = null,
    @SerialName("payment_id") val paymentId: String? = null,
    val reason: String? = null,
    @SerialName("created_at") val createdAt: String,
)

data class CustomerStatementRow(
    val entry: CreditEntry,
    val runningBalanceTzs: Long,
)

@Serializable
data class Expense(
    val id: String,
    @SerialName("shop_id") val shopId: Long,
    val category: String,
    val amount: Long,
    val note: String? = null,
    @SerialName("spent_at") val spentAt: String,
)

@Serializable
data class CashierTotal(
    @SerialName("cashier_id") val cashierId: Long,
    @SerialName("cashier_name") val cashierName: String,
    @SerialName("net_sales") val netSales: Long,
    @SerialName("sales_count") val salesCount: Int,
)

@Serializable
data class DailyReport(
    @SerialName("shop_id") val shopId: Long,
    @SerialName("shop_code") val shopCode: String,
    val date: String,
    val timezone: String,
    @SerialName("gross_sales") val grossSales: Long,
    @SerialName("voids_total") val voidsTotal: Long,
    @SerialName("net_sales") val netSales: Long,
    val cogs: Long,
    @SerialName("gross_profit") val grossProfit: Long,
    @SerialName("expenses_total") val expensesTotal: Long,
    @SerialName("net_profit") val netProfit: Long,
    @SerialName("cash_collected") val cashCollected: Long,
    @SerialName("mobile_money_collected") val mobileMoneyCollected: Long,
    @SerialName("credit_given") val creditGiven: Long,
    @SerialName("credit_collected") val creditCollected: Long,
    @SerialName("sales_count") val salesCount: Int,
    @SerialName("void_count") val voidCount: Int,
    @SerialName("cashier_totals") val cashierTotals: List<CashierTotal> = emptyList(),
)

data class CartLineInput(
    val product: Product,
    val selectedUnit: ProductUnit?,
    val quantityText: String,
)

data class PaymentLineInput(
    val method: PaymentMethod,
    val provider: String? = null,
    val amountTzs: Long,
)

data class SyncStatusState(
    val isOnline: Boolean = false,
    val isSyncing: Boolean = false,
    val pendingOutboxCount: Int = 0,
    val lastSyncAtIso: String? = null,
    val lastError: String? = null,
)
