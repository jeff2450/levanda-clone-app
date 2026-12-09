package com.shopmanager.shared.domain

import com.shopmanager.shared.model.CartLineInput
import com.shopmanager.shared.model.CreditEntry
import com.shopmanager.shared.model.CreditEntryType
import com.shopmanager.shared.model.DispensingLog
import com.shopmanager.shared.model.MovementType
import com.shopmanager.shared.model.PaymentLineInput
import com.shopmanager.shared.model.PaymentMethod
import com.shopmanager.shared.model.PriceTier
import com.shopmanager.shared.model.SaleItem
import com.shopmanager.shared.model.SalePayment
import com.shopmanager.shared.model.SaleRecord
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.model.StockMovement
import com.shopmanager.shared.sync.ReceiptNumberFormatter
import com.shopmanager.shared.util.UuidV7
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate

data class PreparedSaleBundle(
    val sale: SaleRecord,
    val stockMovements: List<StockMovement>,
    val creditEntry: CreditEntry? = null,
    val dispensingLogs: List<DispensingLog> = emptyList(),
)

/**
 * Pure domain builder for offline sales, enforcing TZS integer totals, unit conversion,
 * offline role permissions, stock checks, credit customer requirements, and append-only movements.
 */
object SaleCartEngine {
    fun buildSale(
        shopId: Long,
        shopCode: String,
        deviceCode: String,
        receiptSequence: Long,
        cashierId: Long,
        role: ShopRole,
        priceTier: PriceTier,
        lines: List<CartLineInput>,
        discountAmountTzs: Long,
        payments: List<PaymentLineInput>,
        availableBaseMilliByProduct: Map<String, Long>,
        allowNegativeStock: Boolean,
        customerId: String? = null,
        nowIso: String = Clock.System.now().toString(),
        isPharmacyShop: Boolean = false,
        batchesByProduct: Map<String, List<StockBatch>> = emptyMap(),
        today: LocalDate? = null,
        patientNote: String? = null,
        prescriberNote: String? = null,
    ): PreparedSaleBundle {
        require(lines.isNotEmpty()) { "Cart is empty." }
        require(discountAmountTzs >= 0L) { "Discount cannot be negative." }
        if (discountAmountTzs > 0L) {
            require(role.canGiveDiscount()) { "Role $role is not allowed to apply discounts." }
        }
        require(payments.isNotEmpty()) { "At least one payment is required." }

        val creditAmount = payments.filter { it.method == PaymentMethod.CREDIT }.sumOf { it.amountTzs }
        val resolvedCustomerId = customerId?.takeIf { it.isNotBlank() }
        if (creditAmount > 0L) {
            require(resolvedCustomerId != null) { "Select a customer when selling on credit." }
        }

        val saleId = UuidV7.generate()
        val receiptNumber = ReceiptNumberFormatter.format(shopCode, deviceCode, receiptSequence)

        val saleItems = mutableListOf<SaleItem>()
        val movements = mutableListOf<StockMovement>()
        val dispensingLogs = mutableListOf<DispensingLog>()
        val cumulativeRequestedByProduct = mutableMapOf<String, Long>()
        val remainingBatches = batchesByProduct.mapValues { (_, batches) -> batches.associate { it.id to it.availableMilliUnits }.toMutableMap() }
        var subtotal = 0L

        for (line in lines) {
            val unitPrice = PricingCalculator.resolveUnitPriceTzs(line.product, line.selectedUnit, priceTier)
            val qtyMilli = PricingCalculator.parseMilliUnits(line.quantityText)
            require(qtyMilli > 0L) { "Quantity for ${line.product.name} must be positive." }

            val baseMilli = PricingCalculator.toBaseMilliUnits(line.quantityText, line.selectedUnit)
            require(baseMilli > 0L) { "Base quantity for ${line.product.name} must be positive." }

            val newTotalRequested = (cumulativeRequestedByProduct[line.product.id] ?: 0L) + baseMilli
            cumulativeRequestedByProduct[line.product.id] = newTotalRequested

            if (!allowNegativeStock) {
                val available = availableBaseMilliByProduct[line.product.id] ?: 0L
                require(newTotalRequested <= available) {
                    "Insufficient stock for ${line.product.name}. Available: ${PricingCalculator.formatMilliUnits(available)} ${line.product.baseUnit}"
                }
            }

            val lineTotal = PricingCalculator.computeLineTotalTzs(line.quantityText, unitPrice)
            subtotal += lineTotal

            val unitName = line.selectedUnit?.unitName ?: line.product.baseUnit
            if (isPharmacyShop && (line.product.isPrescriptionOnly || line.product.isControlled)) {
                require(role.canDispenseRestricted()) { "Role $role is not authorized to dispense restricted medicines." }
            }
            val allocations = if (isPharmacyShop) {
                val localBatches = batchesByProduct[line.product.id].orEmpty().map { batch ->
                    batch.copy(availableMilliUnits = remainingBatches[line.product.id]?.get(batch.id) ?: 0L)
                }
                FefoSelector.allocate(localBatches, baseMilli, requireNotNull(today) { "Today is required for pharmacy sales." })
            } else {
                listOf(BatchAllocation(null, "", baseMilli))
            }
            val unitFactorMilli = line.selectedUnit?.let { PricingCalculator.parseMilliUnits(it.conversionFactor) } ?: 1_000L
            var allocatedLineTotal = 0L
            allocations.forEach { allocation ->
                val allocatedQuantityMilli = (allocation.allocatedMilliUnits * 1_000L) / unitFactorMilli
                val allocatedLineTotalTzs = (allocatedQuantityMilli * unitPrice + 500L) / 1_000L
                allocatedLineTotal += allocatedLineTotalTzs
                val itemId = UuidV7.generate()
                saleItems += SaleItem(
                    id = itemId,
                    productId = line.product.id,
                    productName = line.product.name,
                    batchId = allocation.batchId,
                    unitName = unitName,
                    quantity = PricingCalculator.formatMilliUnits(allocatedQuantityMilli),
                    baseQuantity = PricingCalculator.formatMilliUnits(allocation.allocatedMilliUnits),
                    unitPrice = unitPrice,
                    unitCost = line.product.costPrice,
                    discountAmount = 0L,
                    lineTotal = allocatedLineTotalTzs,
                )
                movements += StockMovement(
                    id = UuidV7.generate(),
                    shopId = shopId,
                    productId = line.product.id,
                    batchId = allocation.batchId,
                    movementType = MovementType.SALE,
                    quantityDelta = "-${PricingCalculator.formatMilliUnits(allocation.allocatedMilliUnits)}",
                    unitCost = line.product.costPrice,
                    reason = "Sale $receiptNumber",
                    referenceType = "sale",
                    referenceId = saleId,
                    createdAt = nowIso,
                )
                if (isPharmacyShop) {
                    val remaining = remainingBatches[line.product.id] ?: mutableMapOf()
                    remaining[allocation.batchId!!] = (remaining[allocation.batchId] ?: 0L) - allocation.allocatedMilliUnits
                }
                if (isPharmacyShop && (line.product.isPrescriptionOnly || line.product.isControlled)) {
                    dispensingLogs += DispensingLog(
                        id = UuidV7.generate(),
                        productId = line.product.id,
                        batchId = allocation.batchId,
                        patientNote = patientNote?.takeIf { it.isNotBlank() },
                        prescriberNote = prescriberNote?.takeIf { it.isNotBlank() },
                    )
                }
            }
            if (isPharmacyShop) subtotal += allocatedLineTotal - lineTotal
        }

        val totalAmount = (subtotal - discountAmountTzs).coerceAtLeast(0L)
        val paidSum = payments.sumOf { it.amountTzs }
        require(payments.all { it.amountTzs > 0L }) { "Each payment amount must be positive." }
        require(paidSum == totalAmount) {
            "Payments sum ($paidSum TZS) must equal sale total ($totalAmount TZS)."
        }

        val salePayments = payments.map {
            SalePayment(
                id = UuidV7.generate(),
                method = it.method,
                provider = it.provider?.takeIf { p -> p.isNotBlank() },
                amount = it.amountTzs,
                paidAt = nowIso,
            )
        }

        val creditEntry = if (creditAmount > 0L && resolvedCustomerId != null) {
            CreditEntry(
                id = UuidV7.generate(),
                shopId = shopId,
                customerId = resolvedCustomerId,
                entryType = CreditEntryType.CHARGE,
                amount = creditAmount,
                saleId = saleId,
                reason = "Credit sale $receiptNumber",
                createdAt = nowIso,
            )
        } else {
            null
        }

        val sale = SaleRecord(
            id = saleId,
            shopId = shopId,
            deviceCode = deviceCode,
            cashierId = cashierId,
            customerId = resolvedCustomerId,
            receiptNumber = receiptNumber,
            priceTier = priceTier,
            subtotalAmount = subtotal,
            discountAmount = discountAmountTzs,
            totalAmount = totalAmount,
            status = "completed",
            soldAt = nowIso,
            items = saleItems,
            payments = salePayments,
            synced = false,
        )

        return PreparedSaleBundle(sale = sale, stockMovements = movements, creditEntry = creditEntry, dispensingLogs = dispensingLogs)
    }
}
