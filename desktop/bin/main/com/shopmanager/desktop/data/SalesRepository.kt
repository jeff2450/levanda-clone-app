package com.shopmanager.desktop.data

import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.shared.domain.FefoSelector
import com.shopmanager.shared.domain.PricingCalculator
import com.shopmanager.shared.domain.SaleCartEngine
import com.shopmanager.shared.model.CartLineInput
import com.shopmanager.shared.model.PaymentLineInput
import com.shopmanager.shared.model.PaymentMethod
import com.shopmanager.shared.model.PriceTier
import com.shopmanager.shared.model.SaleItem
import com.shopmanager.shared.model.SalePayment
import com.shopmanager.shared.model.SaleRecord
import com.shopmanager.shared.model.ShopType
import com.shopmanager.shared.util.UuidV7
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.sql.Connection

class SalesRepository(private val db: DesktopDatabase) {
    private val json = Json { encodeDefaults = true }

    fun observeSales(shopId: Long): Flow<List<SaleRecord>> =
        db.dataVersion
            .map { getSales(shopId) }
            .onStart { emit(getSales(shopId)) }

    suspend fun getSales(shopId: Long): List<SaleRecord> = db.query { conn ->
        loadSales(conn, shopId)
    }

    suspend fun completeOfflineSale(
        lines: List<CartLineInput>,
        priceTier: PriceTier,
        discountAmountTzs: Long,
        payments: List<PaymentLineInput>,
        customerId: String? = null,
        patientName: String? = null,
        prescriberName: String? = null,
        prescriptionRef: String? = null,
    ): SaleRecord {
        return db.inTransaction(notifyChange = true) { conn ->
            val session = SessionRepository.readSession(conn)
                ?: error("No active session found.")

            val stockMap = mutableMapOf<String, Long>()
            conn.prepareStatement(
                "SELECT product_id, COALESCE(SUM(quantity_milli), 0) AS qty FROM stock_levels WHERE shop_id = ? GROUP BY product_id"
            ).use { ps ->
                ps.setLong(1, session.shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        stockMap[rs.getString("product_id")] = rs.getLong("qty")
                    }
                }
            }

            // Enforce restricted medicine authorization & FEFO batch allocation before building sale
            val batchAllocationsByProduct = mutableMapOf<String, Pair<String?, String>>() // productId -> (batchId, batchNumber)
            val todayDar = Clock.System.now().toLocalDateTime(TimeZone.of("Africa/Dar_es_Salaam")).date
            for (line in lines) {
                if (line.product.isPrescriptionOnly || line.product.isControlled) {
                    require(session.role.canDispenseRestricted()) {
                        "Restricted medicine '${line.product.name}' requires Pharmacist or Owner role."
                    }
                }
                if (session.shopType == ShopType.PHARMACY) {
                    val baseMilli = PricingCalculator.toBaseMilliUnits(line.quantityText, line.selectedUnit)
                    val batches = CatalogAndStockRepository.loadStockBatchesForProduct(conn, session.shopId, line.product.id)
                    val allocated = FefoSelector.allocate(batches, baseMilli, todayDar)
                    // Primary batch for movement/dispensing tracking (full split handled on server/sub-items)
                    val first = allocated.first()
                    batchAllocationsByProduct[line.product.id] = first.batchId to first.batchNumber
                    stockMap[line.product.id] = batches.filter { it.expiryDate > todayDar }.sumOf { it.availableMilliUnits }
                }
            }

            val now = Clock.System.now().toString()
            val bundle = SaleCartEngine.buildSale(
                shopId = session.shopId,
                shopCode = session.shopCode,
                deviceCode = session.deviceCode,
                receiptSequence = session.nextReceiptSeq,
                cashierId = session.userId,
                role = session.role,
                priceTier = priceTier,
                lines = lines,
                discountAmountTzs = discountAmountTzs,
                payments = payments,
                availableBaseMilliByProduct = stockMap,
                allowNegativeStock = session.allowNegativeStock,
                customerId = customerId,
                nowIso = now,
            )

            val sale = bundle.sale

            conn.prepareStatement(
                """
                INSERT INTO sales (
                    id, shop_id, device_code, cashier_id, customer_id, receipt_number, price_tier,
                    subtotal_amount, discount_amount, total_amount, status, voided_sale_id,
                    void_reason, sold_at, synced
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, ?, 0)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, sale.id)
                ps.setLong(2, sale.shopId)
                ps.setString(3, sale.deviceCode)
                ps.setLong(4, sale.cashierId)
                ps.setString(5, sale.customerId)
                ps.setString(6, sale.receiptNumber)
                ps.setString(7, sale.priceTier.name.lowercase())
                ps.setLong(8, sale.subtotalAmount)
                ps.setLong(9, sale.discountAmount)
                ps.setLong(10, sale.totalAmount)
                ps.setString(11, sale.status)
                ps.setString(12, sale.soldAt)
                ps.executeUpdate()
            }

            val itemsWithBatches = sale.items.map { item ->
                val batchPair = batchAllocationsByProduct[item.productId]
                val resolvedBatchId = item.batchId ?: batchPair?.first
                val updatedItem = item.copy(batchId = resolvedBatchId)

                conn.prepareStatement(
                    """
                    INSERT INTO sale_items (
                        id, shop_id, sale_id, product_id, batch_id, product_name, unit_name,
                        quantity, base_quantity, unit_price, unit_cost, discount_amount, line_total
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, updatedItem.id)
                    ps.setLong(2, sale.shopId)
                    ps.setString(3, sale.id)
                    ps.setString(4, updatedItem.productId)
                    ps.setString(5, updatedItem.batchId)
                    ps.setString(6, updatedItem.productName)
                    ps.setString(7, updatedItem.unitName)
                    ps.setString(8, updatedItem.quantity)
                    ps.setString(9, updatedItem.baseQuantity)
                    ps.setLong(10, updatedItem.unitPrice)
                    ps.setLong(11, updatedItem.unitCost)
                    ps.setLong(12, updatedItem.discountAmount)
                    ps.setLong(13, updatedItem.lineTotal)
                    ps.executeUpdate()
                }

                val sourceLine = lines.firstOrNull { it.product.id == updatedItem.productId }?.product
                if (sourceLine != null && (sourceLine.isPrescriptionOnly || sourceLine.isControlled)) {
                    conn.prepareStatement(
                        """
                        INSERT INTO dispensing_logs (
                            id, shop_id, sale_id, sale_item_id, product_id, product_name,
                            batch_id, batch_number, pharmacist_id, quantity, patient_name,
                            prescriber_name, prescription_ref, notes, dispensed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """.trimIndent()
                    ).use { ps ->
                        ps.setString(1, UuidV7.generate())
                        ps.setLong(2, sale.shopId)
                        ps.setString(3, sale.id)
                        ps.setString(4, updatedItem.id)
                        ps.setString(5, updatedItem.productId)
                        ps.setString(6, updatedItem.productName)
                        ps.setString(7, updatedItem.batchId)
                        ps.setString(8, batchPair?.second)
                        ps.setLong(9, session.userId)
                        ps.setString(10, updatedItem.baseQuantity)
                        ps.setString(11, patientName?.trim()?.takeIf { it.isNotEmpty() })
                        ps.setString(12, prescriberName?.trim()?.takeIf { it.isNotEmpty() })
                        ps.setString(13, prescriptionRef?.trim()?.takeIf { it.isNotEmpty() })
                        ps.setString(14, "Dispensed via ${sale.receiptNumber}")
                        ps.setString(15, now)
                        ps.executeUpdate()
                    }

                    CatalogAndStockRepository.insertLocalAuditLog(
                        conn = conn,
                        shopId = sale.shopId,
                        userId = session.userId,
                        action = "restricted_item_dispensed",
                        entityType = "product",
                        entityId = updatedItem.productId,
                        detailsJson = """{"sale_id":"${sale.id}","receipt_number":"${sale.receiptNumber}"}""",
                        createdAt = now,
                    )
                }

                updatedItem
            }

            for (payment in sale.payments) {
                val methodName = when (payment.method) {
                    PaymentMethod.MOBILE_MONEY -> "mobile_money"
                    PaymentMethod.CREDIT -> "credit"
                    PaymentMethod.CASH -> "cash"
                }
                conn.prepareStatement(
                    """
                    INSERT INTO payments (id, shop_id, sale_id, customer_id, method, provider, amount, paid_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, payment.id)
                    ps.setLong(2, sale.shopId)
                    ps.setString(3, sale.id)
                    ps.setString(4, sale.customerId)
                    ps.setString(5, methodName)
                    ps.setString(6, payment.provider)
                    ps.setLong(7, payment.amount)
                    ps.setString(8, payment.paidAt)
                    ps.executeUpdate()
                }
            }

            val creditEntry = bundle.creditEntry
            if (creditEntry != null) {
                CustomersAndCreditRepository.insertCreditEntryInConn(
                    conn = conn,
                    id = creditEntry.id,
                    shopId = creditEntry.shopId,
                    customerId = creditEntry.customerId,
                    entryType = "charge",
                    amount = creditEntry.amount,
                    saleId = creditEntry.saleId,
                    paymentId = null,
                    reason = creditEntry.reason,
                    createdBy = session.userId,
                    createdAt = creditEntry.createdAt,
                )
            }

            for (mov in bundle.stockMovements) {
                val deltaMilli = -PricingCalculator.parseMilliUnits(mov.quantityDelta.removePrefix("-"))
                val batchId = batchAllocationsByProduct[mov.productId]?.first
                CatalogAndStockRepository.insertMovementAndRebuild(
                    conn = conn,
                    movementId = mov.id,
                    shopId = mov.shopId,
                    productId = mov.productId,
                    batchId = batchId,
                    movementType = "sale",
                    deltaMilli = deltaMilli,
                    unitCost = mov.unitCost,
                    reason = mov.reason,
                    supplierName = null,
                    referenceType = "sale",
                    referenceId = sale.id,
                    userId = session.userId,
                    createdAt = mov.createdAt,
                )
            }

            conn.prepareStatement(
                "UPDATE local_session SET next_receipt_seq = next_receipt_seq + 1 WHERE id = 1"
            ).use { ps ->
                ps.executeUpdate()
            }

            if (sale.discountAmount > 0L) {
                CatalogAndStockRepository.insertLocalAuditLog(
                    conn = conn,
                    shopId = sale.shopId,
                    userId = session.userId,
                    action = "sale_discount_applied",
                    entityType = "sale",
                    entityId = sale.id,
                    detailsJson = """{"receipt_number":"${sale.receiptNumber}","discount_amount":${sale.discountAmount}}""",
                    createdAt = now,
                )
            }

            val syncPayload = buildJsonObject {
                put("device_code", sale.deviceCode)
                if (sale.customerId != null) put("customer_id", sale.customerId)
                if (creditEntry != null) put("credit_entry_id", creditEntry.id)
                put("receipt_number", sale.receiptNumber)
                put("price_tier", sale.priceTier.name.lowercase())
                put("discount_amount", sale.discountAmount)
                put("sold_at", sale.soldAt)
                put(
                    "items",
                    buildJsonArray {
                        for (item in itemsWithBatches) {
                            add(
                                buildJsonObject {
                                    put("id", item.id)
                                    put("product_id", item.productId)
                                    if (item.batchId != null) put("batch_id", item.batchId)
                                    put("unit_name", item.unitName)
                                    put("quantity", item.quantity)
                                    put("base_quantity", item.baseQuantity)
                                    put("unit_price", item.unitPrice)
                                    put("unit_cost", item.unitCost)
                                    put("discount_amount", item.discountAmount)
                                    put("line_total", item.lineTotal)
                                    if (!patientName.isNullOrBlank()) put("patient_name", patientName.trim())
                                    if (!prescriberName.isNullOrBlank()) put("prescriber_name", prescriberName.trim())
                                    if (!prescriptionRef.isNullOrBlank()) put("prescription_ref", prescriptionRef.trim())
                                }
                            )
                        }
                    }
                )
                put(
                    "payments",
                    buildJsonArray {
                        for (payment in sale.payments) {
                            add(
                                buildJsonObject {
                                    put("id", payment.id)
                                    put(
                                        "method",
                                        when (payment.method) {
                                            PaymentMethod.MOBILE_MONEY -> "mobile_money"
                                            PaymentMethod.CREDIT -> "credit"
                                            PaymentMethod.CASH -> "cash"
                                        }
                                    )
                                    if (payment.provider != null) put("provider", payment.provider)
                                    put("amount", payment.amount)
                                    put("paid_at", payment.paidAt)
                                }
                            )
                        }
                    }
                )
            }

            CatalogAndStockRepository.enqueueOutbox(
                conn = conn,
                mutationId = UuidV7.generate(),
                shopId = sale.shopId,
                entityType = "sale",
                entityId = sale.id,
                action = "upsert",
                payloadJson = json.encodeToString(syncPayload),
                createdAt = now,
            )

            sale.copy(items = itemsWithBatches)
        }
    }

    suspend fun voidOfflineSale(saleId: String, reason: String): SaleRecord {
        val cleanReason = reason.trim()
        require(cleanReason.length >= 3) { "Void reason must be at least 3 characters." }

        return db.inTransaction(notifyChange = true) { conn ->
            val session = SessionRepository.readSession(conn)
                ?: error("No active session found.")
            require(session.role.canVoidSale()) {
                "Role ${session.role} is not authorized to void sales."
            }

            val allSales = loadSales(conn, session.shopId)
            val original = allSales.firstOrNull { it.id == saleId }
                ?: error("Sale $saleId not found.")
            require(original.status == "completed") { "Only completed sales can be voided." }
            require(allSales.none { it.voidedSaleId == saleId }) { "This sale has already been voided." }

            val now = Clock.System.now().toString()
            val reversalId = UuidV7.generate()
            val reversalReceipt = "${original.receiptNumber}-VOID"

            conn.prepareStatement(
                """
                INSERT INTO sales (
                    id, shop_id, device_code, cashier_id, customer_id, receipt_number, price_tier,
                    subtotal_amount, discount_amount, total_amount, status, voided_sale_id,
                    void_reason, sold_at, synced
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'void_reversal', ?, ?, ?, 0)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, reversalId)
                ps.setLong(2, original.shopId)
                ps.setString(3, session.deviceCode)
                ps.setLong(4, session.userId)
                ps.setString(5, original.customerId)
                ps.setString(6, reversalReceipt)
                ps.setString(7, original.priceTier.name.lowercase())
                ps.setLong(8, -original.subtotalAmount)
                ps.setLong(9, -original.discountAmount)
                ps.setLong(10, -original.totalAmount)
                ps.setString(11, original.id)
                ps.setString(12, cleanReason)
                ps.setString(13, now)
                ps.executeUpdate()
            }

            for (item in original.items) {
                val baseMilli = PricingCalculator.parseMilliUnits(item.baseQuantity)
                CatalogAndStockRepository.insertMovementAndRebuild(
                    conn = conn,
                    movementId = UuidV7.generate(),
                    shopId = original.shopId,
                    productId = item.productId,
                    batchId = item.batchId,
                    movementType = "void",
                    deltaMilli = baseMilli,
                    unitCost = item.unitCost,
                    reason = "Void ${original.receiptNumber}: $cleanReason",
                    supplierName = null,
                    referenceType = "sale_void",
                    referenceId = reversalId,
                    userId = session.userId,
                    createdAt = now,
                )
            }

            var creditReversed = 0L
            val reversedPayments = original.payments.map { p ->
                val revPayId = UuidV7.generate()
                val methodName = when (p.method) {
                    PaymentMethod.MOBILE_MONEY -> "mobile_money"
                    PaymentMethod.CREDIT -> "credit"
                    PaymentMethod.CASH -> "cash"
                }
                conn.prepareStatement(
                    """
                    INSERT INTO payments (id, shop_id, sale_id, customer_id, method, provider, amount, paid_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, revPayId)
                    ps.setLong(2, original.shopId)
                    ps.setString(3, reversalId)
                    ps.setString(4, original.customerId)
                    ps.setString(5, methodName)
                    ps.setString(6, p.provider)
                    ps.setLong(7, -p.amount)
                    ps.setString(8, now)
                    ps.executeUpdate()
                }
                if (p.method == PaymentMethod.CREDIT) {
                    creditReversed += p.amount
                }
                p.copy(id = revPayId, amount = -p.amount, paidAt = now)
            }

            if (creditReversed > 0L && original.customerId != null) {
                CustomersAndCreditRepository.insertCreditEntryInConn(
                    conn = conn,
                    id = UuidV7.generate(),
                    shopId = original.shopId,
                    customerId = original.customerId!!,
                    entryType = "adjustment",
                    amount = -creditReversed,
                    saleId = reversalId,
                    paymentId = null,
                    reason = "Void ${original.receiptNumber}: $cleanReason",
                    createdBy = session.userId,
                    createdAt = now,
                )
            }

            CatalogAndStockRepository.insertLocalAuditLog(
                conn = conn,
                shopId = original.shopId,
                userId = session.userId,
                action = "sale_voided",
                entityType = "sale",
                entityId = original.id,
                detailsJson = """{"reversal_sale_id":"$reversalId","reason":"${cleanReason.replace("\"", "'")}"}""",
                createdAt = now,
            )

            val payload = buildJsonObject {
                put("voided_sale_id", original.id)
                put("void_reason", cleanReason)
                put("receipt_number", reversalReceipt)
            }
            CatalogAndStockRepository.enqueueOutbox(
                conn = conn,
                mutationId = UuidV7.generate(),
                shopId = original.shopId,
                entityType = "sale_void",
                entityId = reversalId,
                action = "upsert",
                payloadJson = json.encodeToString(payload),
                createdAt = now,
            )

            SaleRecord(
                id = reversalId,
                shopId = original.shopId,
                deviceCode = session.deviceCode,
                cashierId = session.userId,
                customerId = original.customerId,
                receiptNumber = reversalReceipt,
                priceTier = original.priceTier,
                subtotalAmount = -original.subtotalAmount,
                discountAmount = -original.discountAmount,
                totalAmount = -original.totalAmount,
                status = "void_reversal",
                voidedSaleId = original.id,
                voidReason = cleanReason,
                soldAt = now,
                payments = reversedPayments,
                synced = false,
            )
        }
    }

    companion object {
        fun loadSales(conn: Connection, shopId: Long): List<SaleRecord> {
            val itemsBySale = mutableMapOf<String, MutableList<SaleItem>>()
            conn.prepareStatement("SELECT * FROM sale_items WHERE shop_id = ?").use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val saleId = rs.getString("sale_id")
                        itemsBySale.getOrPut(saleId) { mutableListOf() }.add(
                            SaleItem(
                                id = rs.getString("id"),
                                productId = rs.getString("product_id"),
                                batchId = runCatching { rs.getString("batch_id") }.getOrNull(),
                                productName = rs.getString("product_name"),
                                unitName = rs.getString("unit_name"),
                                quantity = rs.getString("quantity"),
                                baseQuantity = rs.getString("base_quantity"),
                                unitPrice = rs.getLong("unit_price"),
                                unitCost = rs.getLong("unit_cost"),
                                discountAmount = rs.getLong("discount_amount"),
                                lineTotal = rs.getLong("line_total"),
                            )
                        )
                    }
                }
            }

            val paymentsBySale = mutableMapOf<String, MutableList<SalePayment>>()
            conn.prepareStatement("SELECT * FROM payments WHERE shop_id = ? AND sale_id IS NOT NULL").use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val saleId = rs.getString("sale_id")
                        val methodStr = rs.getString("method")
                        val method = when (methodStr) {
                            "mobile_money" -> PaymentMethod.MOBILE_MONEY
                            "credit" -> PaymentMethod.CREDIT
                            else -> PaymentMethod.CASH
                        }
                        paymentsBySale.getOrPut(saleId) { mutableListOf() }.add(
                            SalePayment(
                                id = rs.getString("id"),
                                method = method,
                                provider = rs.getString("provider"),
                                amount = rs.getLong("amount"),
                                paidAt = rs.getString("paid_at"),
                            )
                        )
                    }
                }
            }

            val list = mutableListOf<SaleRecord>()
            conn.prepareStatement(
                "SELECT * FROM sales WHERE shop_id = ? ORDER BY sold_at DESC LIMIT 200"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val id = rs.getString("id")
                        val tier = if (rs.getString("price_tier") == "wholesale") PriceTier.WHOLESALE else PriceTier.RETAIL
                        list += SaleRecord(
                            id = id,
                            shopId = rs.getLong("shop_id"),
                            deviceCode = rs.getString("device_code"),
                            cashierId = rs.getLong("cashier_id"),
                            customerId = rs.getString("customer_id"),
                            receiptNumber = rs.getString("receipt_number"),
                            priceTier = tier,
                            subtotalAmount = rs.getLong("subtotal_amount"),
                            discountAmount = rs.getLong("discount_amount"),
                            totalAmount = rs.getLong("total_amount"),
                            status = rs.getString("status"),
                            voidedSaleId = rs.getString("voided_sale_id"),
                            voidReason = rs.getString("void_reason"),
                            soldAt = rs.getString("sold_at"),
                            items = itemsBySale[id].orEmpty(),
                            payments = paymentsBySale[id].orEmpty(),
                            synced = rs.getInt("synced") == 1,
                        )
                    }
                }
            }
            return list
        }
    }
}
