package com.shopmanager.desktop

import com.shopmanager.desktop.data.CatalogAndStockRepository
import com.shopmanager.desktop.data.CustomersAndCreditRepository
import com.shopmanager.desktop.data.ExpensesAndReportsRepository
import com.shopmanager.desktop.data.LocalSession
import com.shopmanager.desktop.data.SalesRepository
import com.shopmanager.desktop.data.SessionRepository
import com.shopmanager.desktop.data.SyncRepository
import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.desktop.ui.DesktopViewModel
import com.shopmanager.shared.model.BatchItem
import com.shopmanager.shared.model.CartLineInput
import com.shopmanager.shared.model.Customer
import com.shopmanager.shared.model.Expense
import com.shopmanager.shared.model.PaymentLineInput
import com.shopmanager.shared.model.PaymentMethod
import com.shopmanager.shared.model.PriceTier
import com.shopmanager.shared.model.Product
import com.shopmanager.shared.model.Shop
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.model.ShopType
import com.shopmanager.shared.model.StockLevel
import com.shopmanager.shared.network.LoginPayload
import com.shopmanager.shared.network.LoginResponse
import com.shopmanager.shared.network.SyncTransport
import com.shopmanager.shared.sync.SyncChangeItem
import com.shopmanager.shared.sync.SyncPullResponse
import com.shopmanager.shared.sync.SyncPushRequest
import com.shopmanager.shared.sync.SyncPushResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DesktopOfflineFlowTest {
    private class FakeSyncTransport : SyncTransport {
        val pushedRequests = mutableListOf<SyncPushRequest>()
        var pullResponse = SyncPullResponse(cursor = 5L, hasMore = false, changes = emptyList())

        override suspend fun login(baseUrl: String, payload: LoginPayload): LoginResponse =
            error("Not needed in this test")

        override suspend fun fetchShops(baseUrl: String, token: String): List<Shop> = emptyList()
        override suspend fun fetchProducts(baseUrl: String, token: String, shopId: Long): List<Product> = emptyList()
        override suspend fun fetchStockLevels(baseUrl: String, token: String, shopId: Long): List<StockLevel> = emptyList()
        override suspend fun fetchBatches(baseUrl: String, token: String, shopId: Long): List<BatchItem> = emptyList()
        override suspend fun fetchCustomers(baseUrl: String, token: String, shopId: Long): List<Customer> = emptyList()
        override suspend fun fetchExpenses(baseUrl: String, token: String, shopId: Long): List<Expense> = emptyList()

        override suspend fun pushSync(baseUrl: String, token: String, request: SyncPushRequest): SyncPushResponse {
            pushedRequests += request
            return SyncPushResponse(
                accepted = request.mutations.map { it.id },
                duplicates = emptyList(),
                rejected = emptyList(),
            )
        }

        override suspend fun pullSync(
            baseUrl: String,
            token: String,
            shopId: Long,
            cursor: Long,
            deviceCode: String,
        ): SyncPullResponse = pullResponse.copy(
            changes = if (cursor == 0L) pullResponse.changes else emptyList(),
        )
    }

    @Test
    fun offline_stock_in_sale_void_credit_expense_report_and_sync_work_end_to_end() = runBlocking {
        val tempDb = File.createTempFile("shop-manager-v03-test-", ".db")
        tempDb.deleteOnExit()

        DesktopDatabase("jdbc:sqlite:${tempDb.absolutePath}").use { db ->
            val sessionRepo = SessionRepository(db)
            val catalogRepo = CatalogAndStockRepository(db)
            val salesRepo = SalesRepository(db)
            val customersRepo = CustomersAndCreditRepository(db)
            val expensesRepo = ExpensesAndReportsRepository(db)
            val transport = FakeSyncTransport()
            val syncRepo = SyncRepository(db, transport, catalogRepo, customersRepo, expensesRepo)

            val session = LocalSession(
                baseUrl = "http://localhost:8000",
                token = "test-token",
                userId = 10L,
                userName = "Amina",
                shopId = 1L,
                shopCode = "HW01",
                shopName = "Hardware",
                shopType = ShopType.HARDWARE,
                allowNegativeStock = false,
                role = ShopRole.MANAGER,
                deviceCode = "POS01",
                lastCursor = 0L,
                lastSyncAt = null,
                nextReceiptSeq = 1L,
            )
            sessionRepo.saveSession(session)

            val product = Product(
                id = "01940000-0000-7000-8000-000000000001",
                shopId = 1L,
                name = "Twin Cable 2.5mm",
                sku = "CBL-25",
                baseUnit = "metre",
                costPrice = 1800L,
                retailPrice = 2500L,
                wholesalePrice = 2200L,
            )
            catalogRepo.upsertProductsFromSync(listOf(product))

            // 1. Offline stock-in: +10.000 metres
            catalogRepo.recordStockIn(
                shopId = 1L,
                userId = 10L,
                role = ShopRole.MANAGER,
                productId = product.id,
                quantityText = "10",
                unitCostTzs = 1800L,
                supplierName = "Dar Cables",
                reason = "Opening stock",
            )
            assertEquals(10_000L, catalogRepo.getProducts(1L).single().availableMilliUnits)

            // 2. Create customer & complete split cash+credit sale (4.000 metres = 10,000 TZS: 4000 cash + 6000 credit)
            val customer = customersRepo.createCustomer(1L, "BuildCo Ltd", "+255712345678", null)
            val creditSale = salesRepo.completeOfflineSale(
                lines = listOf(CartLineInput(product, null, "4")),
                priceTier = PriceTier.RETAIL,
                discountAmountTzs = 0L,
                payments = listOf(
                    PaymentLineInput(PaymentMethod.CASH, null, 4000L),
                    PaymentLineInput(PaymentMethod.CREDIT, null, 6000L),
                ),
                customerId = customer.id,
            )
            assertEquals("HW01-POS01-000001", creditSale.receiptNumber)
            assertEquals(6_000L, catalogRepo.getProducts(1L).single().availableMilliUnits)
            assertEquals(6000L, customersRepo.getCustomers(1L).single().balance)

            // 3. Collect partial credit payment of 2500 via M-Pesa -> balance becomes 3500
            customersRepo.recordCreditPayment(
                shopId = 1L,
                userId = 10L,
                customerId = customer.id,
                method = PaymentMethod.MOBILE_MONEY,
                provider = "M-Pesa",
                amountTzs = 2500L,
                reason = "Part payment",
            )
            val stmtRows = customersRepo.getCustomerStatement(1L, customer.id)
            assertEquals(2, stmtRows.size)
            assertEquals(3500L, stmtRows.last().runningBalanceTzs)

            // 4. Cashier cannot record expense or void sale
            sessionRepo.saveSession(sessionRepo.getSession()!!.copy(role = ShopRole.CASHIER))
            assertFailsWith<IllegalArgumentException> {
                expensesRepo.recordExpense(1L, 10L, ShopRole.CASHIER, "Transport", 1000L, null)
            }
            assertFailsWith<IllegalArgumentException> {
                salesRepo.voidOfflineSale(creditSale.id, "Mistake")
            }

            // 5. Manager records expense (1500 TZS) and computes daily report
            sessionRepo.saveSession(sessionRepo.getSession()!!.copy(role = ShopRole.MANAGER))
            expensesRepo.recordExpense(1L, 10L, ShopRole.MANAGER, "Transport", 1500L, "Boda delivery")

            val reportBeforeVoid = expensesRepo.computeDailyReport(1L, "HW01", DesktopViewModel.todayDarYmd())
            assertEquals(10000L, reportBeforeVoid.netSales)
            assertEquals(7200L, reportBeforeVoid.cogs) // 4 * 1800
            assertEquals(2800L, reportBeforeVoid.grossProfit)
            assertEquals(1500L, reportBeforeVoid.expensesTotal)
            assertEquals(1300L, reportBeforeVoid.netProfit)
            assertEquals(4000L, reportBeforeVoid.cashCollected)
            assertEquals(2500L, reportBeforeVoid.mobileMoneyCollected)
            assertEquals(6000L, reportBeforeVoid.creditGiven)
            assertEquals(2500L, reportBeforeVoid.creditCollected)

            // 6. Voiding the credit sale restores stock and reverses the 6000 credit charge
            val reversal = salesRepo.voidOfflineSale(creditSale.id, "Customer cancelled")
            assertEquals("void_reversal", reversal.status)
            assertEquals(10_000L, catalogRepo.getProducts(1L).single().availableMilliUnits)
            assertEquals(-2500L, customersRepo.getCustomers(1L).single().balance)

            // 7. Outbox has 6 pending mutations (stock_in, customer, sale, credit_payment, expense, sale_void)
            assertEquals(6, syncRepo.countPending(1L))

            val pulledProduct = Product(
                id = "01940000-0000-7000-8000-000000000002",
                shopId = 1L,
                name = "PVC Elbow 1in",
                sku = "PVC-ELB-1",
                baseUnit = "piece",
                costPrice = 500L,
                retailPrice = 800L,
                wholesalePrice = 700L,
            )
            transport.pullResponse = SyncPullResponse(
                cursor = 12L,
                hasMore = false,
                changes = listOf(
                    SyncChangeItem(
                        cursor = 12L,
                        entityType = "product",
                        entityId = pulledProduct.id,
                        action = "upsert",
                        payload = Json.encodeToJsonElement(pulledProduct).jsonObject,
                    )
                ),
            )

            // 8. Sync pushes all 6 mutations and pulls the new product
            val syncState = syncRepo.syncNow()
            assertTrue(syncState.isOnline)
            assertEquals(0, syncState.pendingOutboxCount)
            assertEquals(6, transport.pushedRequests.single().mutations.size)
            assertEquals(12L, sessionRepo.getSession()!!.lastCursor)
            assertEquals(2, catalogRepo.getProducts(1L).size)
            assertTrue(salesRepo.getSales(1L).all { it.synced })

            // 9. Pharmacy FEFO, expired batch blocking, restricted dispensing log, and hot SQLite backup
            val pharmacySession = LocalSession(
                baseUrl = "",
                token = "",
                userId = 20L,
                userName = "Dr. Neema",
                shopId = 2L,
                shopCode = "PH01",
                shopName = "Main Pharmacy",
                shopType = ShopType.PHARMACY,
                allowNegativeStock = false,
                role = ShopRole.PHARMACIST,
                deviceCode = "POS01",
                lastCursor = 0L,
                lastSyncAt = null,
                nextReceiptSeq = 1L,
            )
            sessionRepo.saveSession(pharmacySession)
            val amox = Product(
                id = "01940000-0000-7000-8000-000000000099",
                shopId = 2L,
                name = "Amoxicillin 500mg",
                sku = "AMOX-500",
                baseUnit = "capsule",
                costPrice = 200L,
                retailPrice = 350L,
                wholesalePrice = 300L,
                isPrescriptionOnly = true,
            )
            catalogRepo.upsertProductsFromSync(listOf(amox))

            // Expired batch + unexpired batch
            catalogRepo.recordStockIn(
                shopId = 2L,
                shopType = ShopType.PHARMACY,
                userId = 20L,
                role = ShopRole.PHARMACIST,
                productId = amox.id,
                quantityText = "5",
                unitCostTzs = 200L,
                supplierName = "MedCo",
                reason = "Old batch",
                batchNumber = "EXP-01",
                expiryDateYmd = "2020-01-01",
            )
            catalogRepo.recordStockIn(
                shopId = 2L,
                shopType = ShopType.PHARMACY,
                userId = 20L,
                role = ShopRole.PHARMACIST,
                productId = amox.id,
                quantityText = "4",
                unitCostTzs = 200L,
                supplierName = "MedCo",
                reason = "Fresh batch",
                batchNumber = "OK-02",
                expiryDateYmd = "2028-06-30",
            )

            // Cannot sell 6 because 5 are expired (only 4 unexpired)
            assertFailsWith<IllegalStateException> {
                salesRepo.completeOfflineSale(
                    lines = listOf(CartLineInput(amox, null, "6")),
                    priceTier = PriceTier.RETAIL,
                    discountAmountTzs = 0L,
                    payments = listOf(PaymentLineInput(PaymentMethod.CASH, null, 2100L)),
                )
            }

            // Pharmacist sells 3 capsules -> uses OK-02 and records dispensing log
            salesRepo.completeOfflineSale(
                lines = listOf(CartLineInput(amox, null, "3")),
                priceTier = PriceTier.RETAIL,
                discountAmountTzs = 0L,
                payments = listOf(PaymentLineInput(PaymentMethod.CASH, null, 1050L)),
                patientName = "Asha",
                prescriberName = "Dr. Musa",
            )
            assertEquals(1, catalogRepo.getDispensingLogs(2L).size)
            assertEquals("OK-02", catalogRepo.getDispensingLogs(2L).single().batchNumber)

            val backupFile = File.createTempFile("shop-manager-backup-", ".db")
            backupFile.delete()
            backupFile.deleteOnExit()
            db.exportBackupTo(backupFile.absolutePath)
            assertTrue(backupFile.exists() && backupFile.length() > 0L)
        }
    }
}
