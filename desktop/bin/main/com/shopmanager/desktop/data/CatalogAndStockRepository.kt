package com.shopmanager.desktop.data

import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.shared.domain.PricingCalculator
import com.shopmanager.shared.domain.StockBatch
import com.shopmanager.shared.model.AuditLogEntry
import com.shopmanager.shared.model.BatchItem
import com.shopmanager.shared.model.DispensingLogRecord
import com.shopmanager.shared.model.Product
import com.shopmanager.shared.model.ProductUnit
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.model.ShopType
import com.shopmanager.shared.util.UuidV7
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.sql.Connection

data class ProductWithStock(
    val product: Product,
    val availableMilliUnits: Long,
)

class CatalogAndStockRepository(private val db: DesktopDatabase) {
    private val json = Json { encodeDefaults = true }

    fun observeProducts(shopId: Long): Flow<List<ProductWithStock>> =
        db.dataVersion
            .map { getProducts(shopId) }
            .onStart { emit(getProducts(shopId)) }

    fun observeBatches(shopId: Long): Flow<List<BatchItem>> =
        db.dataVersion
            .map { getBatches(shopId) }
            .onStart { emit(getBatches(shopId)) }

    fun observeDispensingLogs(shopId: Long): Flow<List<DispensingLogRecord>> =
        db.dataVersion
            .map { getDispensingLogs(shopId) }
            .onStart { emit(getDispensingLogs(shopId)) }

    fun observeAuditLogs(shopId: Long): Flow<List<AuditLogEntry>> =
        db.dataVersion
            .map { getAuditLogs(shopId) }
            .onStart { emit(getAuditLogs(shopId)) }

    suspend fun getProducts(shopId: Long): List<ProductWithStock> = db.query { conn ->
        loadProducts(conn, shopId)
    }

    suspend fun getBatches(shopId: Long): List<BatchItem> = db.query { conn ->
        loadBatches(conn, shopId)
    }

    suspend fun getDispensingLogs(shopId: Long): List<DispensingLogRecord> = db.query { conn ->
        val list = mutableListOf<DispensingLogRecord>()
        conn.prepareStatement(
            "SELECT * FROM dispensing_logs WHERE shop_id = ? ORDER BY dispensed_at DESC LIMIT 100"
        ).use { ps ->
            ps.setLong(1, shopId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    list += DispensingLogRecord(
                        id = rs.getString("id"),
                        shopId = rs.getLong("shop_id"),
                        saleId = rs.getString("sale_id"),
                        productId = rs.getString("product_id"),
                        productName = rs.getString("product_name"),
                        batchId = rs.getString("batch_id"),
                        batchNumber = rs.getString("batch_number"),
                        pharmacistId = rs.getLong("pharmacist_id"),
                        quantity = rs.getString("quantity"),
                        patientName = rs.getString("patient_name"),
                        prescriberName = rs.getString("prescriber_name"),
                        prescriptionRef = rs.getString("prescription_ref"),
                        notes = rs.getString("notes"),
                        dispensedAt = rs.getString("dispensed_at"),
                    )
                }
            }
        }
        list
    }

    suspend fun getAuditLogs(shopId: Long): List<AuditLogEntry> = db.query { conn ->
        val list = mutableListOf<AuditLogEntry>()
        conn.prepareStatement(
            "SELECT * FROM local_audit_logs WHERE shop_id = ? ORDER BY created_at DESC LIMIT 200"
        ).use { ps ->
            ps.setLong(1, shopId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    list += AuditLogEntry(
                        id = rs.getString("id"),
                        shopId = rs.getLong("shop_id"),
                        userId = rs.getLong("user_id"),
                        action = rs.getString("action"),
                        entityType = rs.getString("entity_type"),
                        entityId = rs.getString("entity_id"),
                        detailsJson = rs.getString("details_json"),
                        createdAt = rs.getString("created_at"),
                    )
                }
            }
        }
        list
    }

    suspend fun seedDemoCatalogIfEmpty(shopId: Long, userId: Long) {
        if (getProducts(shopId).isNotEmpty()) return

        val now = Clock.System.now().toString()
        val cableId = UuidV7.generate()
        val rollUnitId = UuidV7.generate()
        val cementId = UuidV7.generate()

        val demoProducts = listOf(
            Product(
                id = cableId,
                shopId = shopId,
                name = "Twin & Earth Cable 2.5mm",
                sku = "EL-CABLE-25",
                barcode = "620000000001",
                baseUnit = "metre",
                costPrice = 1800L,
                retailPrice = 2500L,
                wholesalePrice = 2200L,
                lowStockThreshold = "50.000",
                units = listOf(
                    ProductUnit(
                        id = rollUnitId,
                        unitName = "roll",
                        conversionFactor = "100.000",
                        retailPrice = 240000L,
                        wholesalePrice = 215000L,
                        isDefaultSellUnit = false,
                    )
                ),
            ),
            Product(
                id = cementId,
                shopId = shopId,
                name = "Twiga Cement 50kg",
                sku = "CEM-50KG",
                barcode = "620000000003",
                baseUnit = "bag",
                costPrice = 15500L,
                retailPrice = 18000L,
                wholesalePrice = 17000L,
                lowStockThreshold = "20.000",
            ),
        )

        db.inTransaction(notifyChange = true) { conn ->
            for (p in demoProducts) {
                upsertProductInConn(conn, p, now)
            }
            insertMovementAndRebuild(
                conn = conn,
                movementId = UuidV7.generate(),
                shopId = shopId,
                productId = cableId,
                batchId = null,
                movementType = "stock_in",
                deltaMilli = 500_000L,
                unitCost = 1800L,
                reason = "Initial local stock",
                supplierName = "Demo Hardware Depot",
                referenceType = "stock_in",
                referenceId = null,
                userId = userId,
                createdAt = now,
            )
            insertMovementAndRebuild(
                conn = conn,
                movementId = UuidV7.generate(),
                shopId = shopId,
                productId = cementId,
                batchId = null,
                movementType = "stock_in",
                deltaMilli = 120_000L,
                unitCost = 15500L,
                reason = "Initial local stock",
                supplierName = "Demo Cement Depot",
                referenceType = "stock_in",
                referenceId = null,
                userId = userId,
                createdAt = now,
            )
        }
    }

    suspend fun seedDemoPharmacyIfEmpty(shopId: Long, userId: Long) {
        if (getProducts(shopId).isNotEmpty()) return

        val now = Clock.System.now().toString()
        val paraId = UuidV7.generate()
        val amoxId = UuidV7.generate()
        val batchParaId = UuidV7.generate()
        val batchAmoxId = UuidV7.generate()

        val products = listOf(
            Product(
                id = paraId,
                shopId = shopId,
                name = "Paracetamol 500mg",
                sku = "MED-PARA-500",
                barcode = "620000000002",
                baseUnit = "tablet",
                costPrice = 50L,
                retailPrice = 100L,
                wholesalePrice = 80L,
                lowStockThreshold = "100.000",
                isPrescriptionOnly = false,
            ),
            Product(
                id = amoxId,
                shopId = shopId,
                name = "Amoxicillin 500mg",
                sku = "MED-AMOX-500",
                barcode = "620000000004",
                baseUnit = "capsule",
                costPrice = 200L,
                retailPrice = 350L,
                wholesalePrice = 300L,
                lowStockThreshold = "50.000",
                isPrescriptionOnly = true,
            ),
        )

        db.inTransaction(notifyChange = true) { conn ->
            for (p in products) {
                upsertProductInConn(conn, p, now)
            }
            upsertBatchInConn(
                conn,
                BatchItem(batchParaId, shopId, paraId, "PARA-2027A", "2027-06-30", 50L),
            )
            insertMovementAndRebuild(
                conn = conn,
                movementId = UuidV7.generate(),
                shopId = shopId,
                productId = paraId,
                batchId = batchParaId,
                movementType = "stock_in",
                deltaMilli = 500_000L,
                unitCost = 50L,
                reason = "Initial pharmacy batch",
                supplierName = "MedSupply TZ",
                referenceType = "stock_in",
                referenceId = null,
                userId = userId,
                createdAt = now,
            )
            upsertBatchInConn(
                conn,
                BatchItem(batchAmoxId, shopId, amoxId, "AMOX-2027B", "2027-02-28", 200L),
            )
            insertMovementAndRebuild(
                conn = conn,
                movementId = UuidV7.generate(),
                shopId = shopId,
                productId = amoxId,
                batchId = batchAmoxId,
                movementType = "stock_in",
                deltaMilli = 200_000L,
                unitCost = 200L,
                reason = "Initial pharmacy batch",
                supplierName = "MedSupply TZ",
                referenceType = "stock_in",
                referenceId = null,
                userId = userId,
                createdAt = now,
            )
        }
    }

    suspend fun upsertProductsFromSync(products: List<Product>) {
        if (products.isEmpty()) return
        val now = Clock.System.now().toString()
        db.inTransaction(notifyChange = true) { conn ->
            for (product in products) {
                upsertProductInConn(conn, product, now)
            }
        }
    }

    suspend fun upsertBatchesFromSync(batches: List<BatchItem>) {
        if (batches.isEmpty()) return
        db.inTransaction(notifyChange = true) { conn ->
            for (batch in batches) {
                upsertBatchInConn(conn, batch)
            }
        }
    }

    suspend fun upsertStockLevelFromSync(
        shopId: Long,
        id: String,
        productId: String,
        batchId: String?,
        quantityText: String,
    ) {
        val milli = PricingCalculator.parseMilliUnits(quantityText)
        val now = Clock.System.now().toString()
        val batchKey = batchId ?: ""
        db.inTransaction(notifyChange = true) { conn ->
            conn.prepareStatement(
                """
                INSERT INTO stock_levels (id, shop_id, product_id, batch_id, batch_key, quantity_milli, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(shop_id, product_id, batch_key) DO UPDATE SET
                    quantity_milli = excluded.quantity_milli,
                    updated_at = excluded.updated_at
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, id)
                ps.setLong(2, shopId)
                ps.setString(3, productId)
                ps.setString(4, batchId)
                ps.setString(5, batchKey)
                ps.setLong(6, milli)
                ps.setString(7, now)
                ps.executeUpdate()
            }
        }
    }

    suspend fun recordStockIn(
        shopId: Long,
        shopType: ShopType = ShopType.HARDWARE,
        userId: Long,
        role: ShopRole,
        productId: String,
        quantityText: String,
        unitCostTzs: Long?,
        supplierName: String?,
        reason: String,
        batchNumber: String? = null,
        expiryDateYmd: String? = null,
    ) {
        require(role.canManageStock()) { "Role $role is not authorized to record stock-in." }
        val deltaMilli = PricingCalculator.parseMilliUnits(quantityText)
        require(deltaMilli > 0L) { "Stock-in quantity must be positive." }

        val cleanBatch = batchNumber?.trim()?.takeIf { it.isNotEmpty() }
        val cleanExpiry = expiryDateYmd?.trim()?.takeIf { it.isNotEmpty() }
        if (shopType == ShopType.PHARMACY) {
            require(cleanBatch != null && cleanExpiry != null) {
                "Pharmacy stock-in requires batch number and expiry date (YYYY-MM-DD)."
            }
            LocalDate.parse(cleanExpiry)
        }

        val movementId = UuidV7.generate()
        val mutationId = UuidV7.generate()
        val now = Clock.System.now().toString()

        db.inTransaction(notifyChange = true) { conn ->
            var resolvedBatchId: String? = null
            if (cleanBatch != null && cleanExpiry != null) {
                val existingBatchId = findBatchId(conn, shopId, productId, cleanBatch)
                resolvedBatchId = existingBatchId ?: UuidV7.generate()
                if (existingBatchId == null) {
                    upsertBatchInConn(
                        conn,
                        BatchItem(
                            id = resolvedBatchId,
                            shopId = shopId,
                            productId = productId,
                            batchNumber = cleanBatch,
                            expiryDate = cleanExpiry,
                            costPrice = unitCostTzs ?: 0L,
                        ),
                    )
                }
            }

            val payload = buildJsonObject {
                put("product_id", productId)
                if (resolvedBatchId != null) put("batch_id", resolvedBatchId)
                if (cleanBatch != null) put("batch_number", cleanBatch)
                if (cleanExpiry != null) put("expiry_date", cleanExpiry)
                put("quantity", PricingCalculator.formatMilliUnits(deltaMilli))
                if (unitCostTzs != null) put("unit_cost", unitCostTzs)
                if (!supplierName.isNullOrBlank()) put("supplier_name", supplierName.trim())
                put("reason", reason.ifBlank { "Stock-in" })
                put("created_at", now)
            }

            insertMovementAndRebuild(
                conn = conn,
                movementId = movementId,
                shopId = shopId,
                productId = productId,
                batchId = resolvedBatchId,
                movementType = "stock_in",
                deltaMilli = deltaMilli,
                unitCost = unitCostTzs,
                reason = reason.ifBlank { "Stock-in" },
                supplierName = supplierName?.trim(),
                referenceType = "stock_in",
                referenceId = movementId,
                userId = userId,
                createdAt = now,
            )

            insertLocalAuditLog(
                conn = conn,
                shopId = shopId,
                userId = userId,
                action = "stock_in_recorded",
                entityType = "stock_movement",
                entityId = movementId,
                detailsJson = json.encodeToString(payload),
                createdAt = now,
            )

            enqueueOutbox(
                conn = conn,
                mutationId = mutationId,
                shopId = shopId,
                entityType = "stock_in",
                entityId = movementId,
                action = "upsert",
                payloadJson = json.encodeToString(payload),
                createdAt = now,
            )
        }
    }

    companion object {
        private fun findBatchId(conn: Connection, shopId: Long, productId: String, batchNumber: String): String? {
            conn.prepareStatement(
                "SELECT id FROM batches WHERE shop_id = ? AND product_id = ? AND batch_number = ?"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.setString(2, productId)
                ps.setString(3, batchNumber)
                ps.executeQuery().use { rs ->
                    return if (rs.next()) rs.getString("id") else null
                }
            }
        }

        fun loadBatches(conn: Connection, shopId: Long): List<BatchItem> {
            val stockByBatch = mutableMapOf<String, Long>()
            conn.prepareStatement(
                "SELECT batch_id, quantity_milli FROM stock_levels WHERE shop_id = ? AND batch_id IS NOT NULL"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        stockByBatch[rs.getString("batch_id")] = rs.getLong("quantity_milli")
                    }
                }
            }

            val list = mutableListOf<BatchItem>()
            conn.prepareStatement(
                "SELECT * FROM batches WHERE shop_id = ? AND active = 1 ORDER BY expiry_date ASC"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val id = rs.getString("id")
                        list += BatchItem(
                            id = id,
                            shopId = rs.getLong("shop_id"),
                            productId = rs.getString("product_id"),
                            batchNumber = rs.getString("batch_number"),
                            expiryDate = rs.getString("expiry_date"),
                            costPrice = rs.getLong("cost_price"),
                            quantity = PricingCalculator.formatMilliUnits(stockByBatch[id] ?: 0L),
                        )
                    }
                }
            }
            return list
        }

        fun loadStockBatchesForProduct(conn: Connection, shopId: Long, productId: String): List<StockBatch> {
            val list = mutableListOf<StockBatch>()
            conn.prepareStatement(
                """
                SELECT b.id, b.product_id, b.batch_number, b.expiry_date, COALESCE(sl.quantity_milli, 0) AS qty
                FROM batches b
                LEFT JOIN stock_levels sl ON sl.batch_id = b.id AND sl.shop_id = b.shop_id
                WHERE b.shop_id = ? AND b.product_id = ? AND b.active = 1
                ORDER BY b.expiry_date ASC
                """.trimIndent()
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.setString(2, productId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        list += StockBatch(
                            id = rs.getString("id"),
                            productId = rs.getString("product_id"),
                            batchNumber = rs.getString("batch_number"),
                            expiryDate = LocalDate.parse(rs.getString("expiry_date")),
                            availableMilliUnits = rs.getLong("qty"),
                        )
                    }
                }
            }
            return list
        }

        fun upsertBatchInConn(conn: Connection, batch: BatchItem) {
            conn.prepareStatement(
                """
                INSERT INTO batches (id, shop_id, product_id, batch_number, expiry_date, cost_price, active)
                VALUES (?, ?, ?, ?, ?, ?, 1)
                ON CONFLICT(shop_id, product_id, batch_number) DO UPDATE SET
                    expiry_date = excluded.expiry_date,
                    cost_price = excluded.cost_price,
                    active = 1
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, batch.id)
                ps.setLong(2, batch.shopId)
                ps.setString(3, batch.productId)
                ps.setString(4, batch.batchNumber)
                ps.setString(5, batch.expiryDate)
                ps.setLong(6, batch.costPrice)
                ps.executeUpdate()
            }
        }

        fun loadProducts(conn: Connection, shopId: Long): List<ProductWithStock> {
            val unitsByProduct = mutableMapOf<String, MutableList<ProductUnit>>()
            conn.prepareStatement(
                "SELECT * FROM product_units WHERE shop_id = ? ORDER BY unit_name"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val prodId = rs.getString("product_id")
                        val unit = ProductUnit(
                            id = rs.getString("id"),
                            unitName = rs.getString("unit_name"),
                            conversionFactor = rs.getString("conversion_factor"),
                            retailPrice = rs.getObject("retail_price")?.let { (it as Number).toLong() },
                            wholesalePrice = rs.getObject("wholesale_price")?.let { (it as Number).toLong() },
                            isDefaultSellUnit = rs.getInt("is_default_sell_unit") == 1,
                        )
                        unitsByProduct.getOrPut(prodId) { mutableListOf() }.add(unit)
                    }
                }
            }

            val stockByProduct = mutableMapOf<String, Long>()
            conn.prepareStatement(
                "SELECT product_id, COALESCE(SUM(quantity_milli), 0) AS qty FROM stock_levels WHERE shop_id = ? GROUP BY product_id"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        stockByProduct[rs.getString("product_id")] = rs.getLong("qty")
                    }
                }
            }

            val list = mutableListOf<ProductWithStock>()
            conn.prepareStatement(
                "SELECT * FROM products WHERE shop_id = ? AND active = 1 ORDER BY name"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val id = rs.getString("id")
                        val product = Product(
                            id = id,
                            shopId = rs.getLong("shop_id"),
                            categoryId = rs.getString("category_id"),
                            name = rs.getString("name"),
                            sku = rs.getString("sku"),
                            barcode = rs.getString("barcode"),
                            baseUnit = rs.getString("base_unit"),
                            costPrice = rs.getLong("cost_price"),
                            retailPrice = rs.getLong("retail_price"),
                            wholesalePrice = rs.getLong("wholesale_price"),
                            lowStockThreshold = rs.getString("low_stock_threshold"),
                            isPrescriptionOnly = rs.getInt("is_prescription_only") == 1,
                            isControlled = rs.getInt("is_controlled") == 1,
                            active = rs.getInt("active") == 1,
                            units = unitsByProduct[id].orEmpty(),
                        )
                        list += ProductWithStock(
                            product = product,
                            availableMilliUnits = stockByProduct[id] ?: 0L,
                        )
                    }
                }
            }
            return list
        }

        fun upsertProductInConn(conn: Connection, product: Product, updatedAt: String) {
            conn.prepareStatement(
                """
                INSERT INTO products (
                    id, shop_id, category_id, name, sku, barcode, base_unit, cost_price,
                    retail_price, wholesale_price, low_stock_threshold, is_prescription_only,
                    is_controlled, active, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    category_id = excluded.category_id,
                    name = excluded.name,
                    sku = excluded.sku,
                    barcode = excluded.barcode,
                    base_unit = excluded.base_unit,
                    cost_price = excluded.cost_price,
                    retail_price = excluded.retail_price,
                    wholesale_price = excluded.wholesale_price,
                    low_stock_threshold = excluded.low_stock_threshold,
                    is_prescription_only = excluded.is_prescription_only,
                    is_controlled = excluded.is_controlled,
                    active = excluded.active,
                    updated_at = excluded.updated_at
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, product.id)
                ps.setLong(2, product.shopId)
                ps.setString(3, product.categoryId)
                ps.setString(4, product.name)
                ps.setString(5, product.sku)
                ps.setString(6, product.barcode)
                ps.setString(7, product.baseUnit)
                ps.setLong(8, product.costPrice)
                ps.setLong(9, product.retailPrice)
                ps.setLong(10, product.wholesalePrice)
                ps.setString(11, product.lowStockThreshold)
                ps.setInt(12, if (product.isPrescriptionOnly) 1 else 0)
                ps.setInt(13, if (product.isControlled) 1 else 0)
                ps.setInt(14, if (product.active) 1 else 0)
                ps.setString(15, updatedAt)
                ps.executeUpdate()
            }

            conn.prepareStatement("DELETE FROM product_units WHERE product_id = ?").use { ps ->
                ps.setString(1, product.id)
                ps.executeUpdate()
            }

            for (unit in product.units) {
                conn.prepareStatement(
                    """
                    INSERT INTO product_units (
                        id, shop_id, product_id, unit_name, conversion_factor,
                        retail_price, wholesale_price, is_default_sell_unit
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, unit.id)
                    ps.setLong(2, product.shopId)
                    ps.setString(3, product.id)
                    ps.setString(4, unit.unitName)
                    ps.setString(5, unit.conversionFactor)
                    val retail = unit.retailPrice
                    val wholesale = unit.wholesalePrice
                    if (retail != null) ps.setLong(6, retail) else ps.setNull(6, java.sql.Types.INTEGER)
                    if (wholesale != null) ps.setLong(7, wholesale) else ps.setNull(7, java.sql.Types.INTEGER)
                    ps.setInt(8, if (unit.isDefaultSellUnit) 1 else 0)
                    ps.executeUpdate()
                }
            }
        }

        fun insertMovementAndRebuild(
            conn: Connection,
            movementId: String,
            shopId: Long,
            productId: String,
            batchId: String? = null,
            movementType: String,
            deltaMilli: Long,
            unitCost: Long?,
            reason: String?,
            supplierName: String?,
            referenceType: String?,
            referenceId: String?,
            userId: Long,
            createdAt: String,
        ) {
            conn.prepareStatement(
                """
                INSERT OR IGNORE INTO stock_movements (
                    id, shop_id, product_id, batch_id, movement_type, quantity_delta_milli,
                    unit_cost, reason, supplier_name, reference_type, reference_id, created_by, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, movementId)
                ps.setLong(2, shopId)
                ps.setString(3, productId)
                ps.setString(4, batchId)
                ps.setString(5, movementType)
                ps.setLong(6, deltaMilli)
                if (unitCost != null) ps.setLong(7, unitCost) else ps.setNull(7, java.sql.Types.INTEGER)
                ps.setString(8, reason)
                ps.setString(9, supplierName)
                ps.setString(10, referenceType)
                ps.setString(11, referenceId)
                ps.setLong(12, userId)
                ps.setString(13, createdAt)
                ps.executeUpdate()
            }

            val batchKey = batchId ?: ""
            var totalMilli = 0L
            conn.prepareStatement(
                "SELECT COALESCE(SUM(quantity_delta_milli), 0) AS total FROM stock_movements WHERE shop_id = ? AND product_id = ? AND COALESCE(batch_id, '') = ?"
            ).use { ps ->
                ps.setLong(1, shopId)
                ps.setString(2, productId)
                ps.setString(3, batchKey)
                ps.executeQuery().use { rs ->
                    if (rs.next()) totalMilli = rs.getLong("total")
                }
            }

            conn.prepareStatement(
                """
                INSERT INTO stock_levels (id, shop_id, product_id, batch_id, batch_key, quantity_milli, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(shop_id, product_id, batch_key) DO UPDATE SET
                    quantity_milli = excluded.quantity_milli,
                    updated_at = excluded.updated_at
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, UuidV7.generate())
                ps.setLong(2, shopId)
                ps.setString(3, productId)
                ps.setString(4, batchId)
                ps.setString(5, batchKey)
                ps.setLong(6, totalMilli)
                ps.setString(7, createdAt)
                ps.executeUpdate()
            }
        }

        fun insertLocalAuditLog(
            conn: Connection,
            shopId: Long,
            userId: Long,
            action: String,
            entityType: String,
            entityId: String,
            detailsJson: String?,
            createdAt: String,
        ) {
            conn.prepareStatement(
                """
                INSERT INTO local_audit_logs (id, shop_id, user_id, action, entity_type, entity_id, details_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, UuidV7.generate())
                ps.setLong(2, shopId)
                ps.setLong(3, userId)
                ps.setString(4, action)
                ps.setString(5, entityType)
                ps.setString(6, entityId)
                ps.setString(7, detailsJson)
                ps.setString(8, createdAt)
                ps.executeUpdate()
            }
        }

        fun enqueueOutbox(
            conn: Connection,
            mutationId: String,
            shopId: Long,
            entityType: String,
            entityId: String,
            action: String,
            payloadJson: String,
            createdAt: String,
        ) {
            conn.prepareStatement(
                """
                INSERT INTO sync_outbox (id, shop_id, entity_type, entity_id, action, payload_json, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, 'pending', ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, mutationId)
                ps.setLong(2, shopId)
                ps.setString(3, entityType)
                ps.setString(4, entityId)
                ps.setString(5, action)
                ps.setString(6, payloadJson)
                ps.setString(7, createdAt)
                ps.executeUpdate()
            }
        }
    }
}
