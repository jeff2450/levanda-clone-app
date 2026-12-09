package com.shopmanager.desktop.ui

import com.shopmanager.desktop.data.CatalogAndStockRepository
import com.shopmanager.desktop.data.CustomersAndCreditRepository
import com.shopmanager.desktop.data.ExpensesAndReportsRepository
import com.shopmanager.desktop.data.LocalSession
import com.shopmanager.desktop.data.ProductWithStock
import com.shopmanager.desktop.data.SalesRepository
import com.shopmanager.desktop.data.SessionRepository
import com.shopmanager.desktop.data.SyncRepository
import com.shopmanager.desktop.db.DesktopDatabase
import com.shopmanager.shared.domain.PricingCalculator
import com.shopmanager.shared.model.AuditLogEntry
import com.shopmanager.shared.model.BatchItem
import com.shopmanager.shared.model.CartLineInput
import com.shopmanager.shared.model.Customer
import com.shopmanager.shared.model.CustomerStatementRow
import com.shopmanager.shared.model.DailyReport
import com.shopmanager.shared.model.DispensingLogRecord
import com.shopmanager.shared.model.Expense
import com.shopmanager.shared.model.PaymentLineInput
import com.shopmanager.shared.model.PaymentMethod
import com.shopmanager.shared.model.PriceTier
import com.shopmanager.shared.model.ProductUnit
import com.shopmanager.shared.model.SaleRecord
import com.shopmanager.shared.model.Shop
import com.shopmanager.shared.model.ShopRole
import com.shopmanager.shared.model.ShopType
import com.shopmanager.shared.model.SyncStatusState
import com.shopmanager.shared.network.LoginPayload
import com.shopmanager.shared.network.SyncTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.io.File

enum class DesktopTab {
    CASHIER,
    STOCK_IN,
    CUSTOMERS,
    EXPENSES,
    REPORTS,
    PHARMACY,
    AUDIT,
    SALES_HISTORY,
}

data class CartRowUi(
    val rowId: String,
    val productWithStock: ProductWithStock,
    val selectedUnit: ProductUnit?,
    val quantityText: String,
    val unitPriceTzs: Long,
    val lineTotalTzs: Long,
)

data class PaymentRowUi(
    val id: String,
    val method: PaymentMethod,
    val provider: String,
    val amountText: String,
)

data class DesktopUiState(
    val session: LocalSession? = null,
    val activeTab: DesktopTab = DesktopTab.CASHIER,
    val syncStatus: SyncStatusState = SyncStatusState(),
    val searchQuery: String = "",
    val allProducts: List<ProductWithStock> = emptyList(),
    val filteredProducts: List<ProductWithStock> = emptyList(),
    val batches: List<BatchItem> = emptyList(),
    val dispensingLogs: List<DispensingLogRecord> = emptyList(),
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val priceTier: PriceTier = PriceTier.RETAIL,
    val cart: List<CartRowUi> = emptyList(),
    val selectedCustomer: Customer? = null,
    val patientName: String = "",
    val prescriberName: String = "",
    val prescriptionRef: String = "",
    val discountText: String = "0",
    val payments: List<PaymentRowUi> = listOf(PaymentRowUi("pay-1", PaymentMethod.CASH, "", "")),
    val customers: List<Customer> = emptyList(),
    val statementCustomer: Customer? = null,
    val statementRows: List<CustomerStatementRow> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val reportDateYmd: String = DesktopViewModel.todayDarYmd(),
    val dailyReport: DailyReport? = null,
    val salesHistory: List<SaleRecord> = emptyList(),
    val lastCompletedSale: SaleRecord? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isBusy: Boolean = false,
) {
    val subtotalTzs: Long get() = cart.sumOf { it.lineTotalTzs }
    val discountTzs: Long get() = discountText.trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
    val totalTzs: Long get() = (subtotalTzs - discountTzs).coerceAtLeast(0L)
    val hasRestrictedInCart: Boolean
        get() = cart.any { it.productWithStock.product.isPrescriptionOnly || it.productWithStock.product.isControlled }
}

class DesktopViewModel(
    private val scope: CoroutineScope,
    private val db: DesktopDatabase,
    private val transport: SyncTransport,
    private val sessionRepo: SessionRepository,
    private val catalogRepo: CatalogAndStockRepository,
    private val salesRepo: SalesRepository,
    private val customersRepo: CustomersAndCreditRepository,
    private val expensesRepo: ExpensesAndReportsRepository,
    private val syncRepo: SyncRepository,
) {
    private val _uiState = MutableStateFlow(DesktopUiState())
    val uiState: StateFlow<DesktopUiState> = _uiState.asStateFlow()

    private var shopObserverJob: Job? = null
    private var syncTimerJob: Job? = null
    private var rowSeq = 1

    init {
        scope.launch(Dispatchers.IO) {
            sessionRepo.observeSession().collectLatest { session ->
                _uiState.update { it.copy(session = session) }
                shopObserverJob?.cancel()
                syncTimerJob?.cancel()

                if (session != null) {
                    observeShopData(session)
                    startBackgroundSyncLoop()
                } else {
                    _uiState.update {
                        it.copy(
                            allProducts = emptyList(),
                            filteredProducts = emptyList(),
                            batches = emptyList(),
                            dispensingLogs = emptyList(),
                            auditLogs = emptyList(),
                            customers = emptyList(),
                            expenses = emptyList(),
                            salesHistory = emptyList(),
                            cart = emptyList(),
                            dailyReport = null,
                        )
                    }
                }
            }
        }
    }

    private fun observeShopData(session: LocalSession) {
        val shopId = session.shopId
        shopObserverJob = scope.launch(Dispatchers.IO) {
            launch {
                catalogRepo.observeProducts(shopId).collectLatest { products ->
                    _uiState.update { state ->
                        state.copy(
                            allProducts = products,
                            filteredProducts = filterProducts(products, state.searchQuery),
                        )
                    }
                }
            }
            launch {
                catalogRepo.observeBatches(shopId).collectLatest { batches ->
                    _uiState.update { it.copy(batches = batches) }
                }
            }
            launch {
                catalogRepo.observeDispensingLogs(shopId).collectLatest { logs ->
                    _uiState.update { it.copy(dispensingLogs = logs) }
                }
            }
            launch {
                catalogRepo.observeAuditLogs(shopId).collectLatest { logs ->
                    _uiState.update { it.copy(auditLogs = logs) }
                }
            }
            launch {
                salesRepo.observeSales(shopId).collectLatest { sales ->
                    _uiState.update { it.copy(salesHistory = sales) }
                    refreshDailyReport(session)
                }
            }
            launch {
                customersRepo.observeCustomers(shopId).collectLatest { customers ->
                    _uiState.update { state ->
                        val refreshedSelected = state.selectedCustomer?.let { sel ->
                            customers.firstOrNull { it.id == sel.id }
                        }
                        state.copy(customers = customers, selectedCustomer = refreshedSelected)
                    }
                }
            }
            launch {
                expensesRepo.observeExpenses(shopId).collectLatest { expenses ->
                    _uiState.update { it.copy(expenses = expenses) }
                    refreshDailyReport(session)
                }
            }
            launch {
                syncRepo.observePendingCount(shopId).collectLatest { pending ->
                    _uiState.update { state ->
                        state.copy(syncStatus = state.syncStatus.copy(pendingOutboxCount = pending))
                    }
                }
            }
        }
    }

    private suspend fun refreshDailyReport(session: LocalSession) {
        val dateYmd = _uiState.value.reportDateYmd
        val report = runCatching {
            expensesRepo.computeDailyReport(session.shopId, session.shopCode, dateYmd)
        }.getOrNull()
        _uiState.update { it.copy(dailyReport = report) }
    }

    private fun startBackgroundSyncLoop() {
        syncTimerJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                triggerSync()
                delay(15_000L)
            }
        }
    }

    fun triggerSync() {
        scope.launch(Dispatchers.IO) {
            if (_uiState.value.syncStatus.isSyncing) return@launch
            _uiState.update { it.copy(syncStatus = it.syncStatus.copy(isSyncing = true)) }
            val result = syncRepo.syncNow()
            _uiState.update { it.copy(syncStatus = result) }
        }
    }

    fun loginOnline(baseUrl: String, login: String, password: String, deviceCode: String) {
        scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val res = transport.login(
                    baseUrl = baseUrl,
                    payload = LoginPayload(login = login.trim(), password = password, deviceCode = deviceCode.trim()),
                )
                val firstShop = res.user.shops.firstOrNull()
                    ?: error("User is not assigned to any active shop.")
                val remoteShops = transport.fetchShops(baseUrl, res.token)
                val matchedShop = remoteShops.firstOrNull { it.id == firstShop.id }

                val session = LocalSession(
                    baseUrl = baseUrl.trim().trimEnd('/'),
                    token = res.token,
                    userId = res.user.id,
                    userName = res.user.name,
                    shopId = firstShop.id,
                    shopCode = firstShop.code,
                    shopName = firstShop.name,
                    shopType = if (firstShop.shopType == "pharmacy") ShopType.PHARMACY else ShopType.HARDWARE,
                    allowNegativeStock = matchedShop?.allowNegativeStock ?: false,
                    role = firstShop.role,
                    deviceCode = deviceCode.trim().uppercase().ifBlank { "POS01" },
                    lastCursor = 0L,
                    lastSyncAt = null,
                    nextReceiptSeq = 1L,
                    availableShops = remoteShops,
                )
                sessionRepo.saveSession(session)
                val syncResult = syncRepo.syncNow()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        syncStatus = syncResult,
                        statusMessage = "Signed in to ${session.shopName}.",
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Login failed: ${t.message}")
                }
            }
        }
    }

    fun startOfflineDemoSession(role: ShopRole = ShopRole.OWNER) {
        scope.launch(Dispatchers.IO) {
            val hardwareShop = Shop(1L, "HW01", "Main Hardware & Building Materials", ShopType.HARDWARE, false, role = role)
            val pharmacyShop = Shop(2L, "PH01", "Main Pharmacy", ShopType.PHARMACY, false, role = role)
            val defaultShop = if (role == ShopRole.PHARMACIST) pharmacyShop else hardwareShop

            val session = LocalSession(
                baseUrl = "",
                token = "",
                userId = 1L,
                userName = "Local ${role.name.lowercase().replaceFirstChar { it.uppercase() }}",
                shopId = defaultShop.id,
                shopCode = defaultShop.code,
                shopName = defaultShop.name,
                shopType = defaultShop.shopType,
                allowNegativeStock = false,
                role = role,
                deviceCode = "POS01",
                lastCursor = 0L,
                lastSyncAt = null,
                nextReceiptSeq = 1L,
                availableShops = listOf(hardwareShop, pharmacyShop),
            )
            sessionRepo.saveSession(session)
            catalogRepo.seedDemoCatalogIfEmpty(hardwareShop.id, session.userId)
            catalogRepo.seedDemoPharmacyIfEmpty(pharmacyShop.id, session.userId)
            customersRepo.seedDemoCustomerIfEmpty(hardwareShop.id)
            customersRepo.seedDemoCustomerIfEmpty(pharmacyShop.id)
            _uiState.update {
                it.copy(
                    statusMessage = "Started offline demo session (${session.shopCode}-${session.deviceCode}).",
                    errorMessage = null,
                )
            }
        }
    }

    fun switchShop(shop: Shop) {
        scope.launch(Dispatchers.IO) {
            sessionRepo.switchActiveShop(shop)
            _uiState.update {
                it.copy(
                    activeTab = DesktopTab.CASHIER,
                    cart = emptyList(),
                    selectedCustomer = null,
                    statusMessage = "Switched to ${shop.name} (${shop.code}).",
                    errorMessage = null,
                )
            }
            triggerSync()
        }
    }

    fun logout() {
        scope.launch(Dispatchers.IO) {
            sessionRepo.clearSession()
            _uiState.update { DesktopUiState() }
        }
    }

    fun selectTab(tab: DesktopTab) {
        _uiState.update { it.copy(activeTab = tab, errorMessage = null, statusMessage = null) }
        if (tab == DesktopTab.REPORTS) {
            val session = _uiState.value.session ?: return
            scope.launch(Dispatchers.IO) { refreshDailyReport(session) }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                filteredProducts = filterProducts(state.allProducts, query),
            )
        }
    }

    fun onSearchSubmitted() {
        val state = _uiState.value
        val q = state.searchQuery.trim()
        if (q.isEmpty()) return

        val exact = state.allProducts.firstOrNull {
            it.product.barcode.equals(q, ignoreCase = true) || it.product.sku.equals(q, ignoreCase = true)
        } ?: state.filteredProducts.firstOrNull()

        if (exact != null) {
            addToCart(exact)
            onSearchQueryChanged("")
        }
    }

    fun setPriceTier(tier: PriceTier) {
        _uiState.update { state ->
            val updatedCart = state.cart.map { row ->
                val price = PricingCalculator.resolveUnitPriceTzs(row.productWithStock.product, row.selectedUnit, tier)
                val lineTotal = runCatching { PricingCalculator.computeLineTotalTzs(row.quantityText, price) }.getOrDefault(0L)
                row.copy(unitPriceTzs = price, lineTotalTzs = lineTotal)
            }
            reconcileSinglePayment(state.copy(priceTier = tier, cart = updatedCart))
        }
    }

    fun selectCartCustomer(customer: Customer?) {
        _uiState.update { it.copy(selectedCustomer = customer, errorMessage = null) }
    }

    fun updateDispensingNotes(patient: String, prescriber: String, ref: String) {
        _uiState.update { it.copy(patientName = patient, prescriberName = prescriber, prescriptionRef = ref) }
    }

    fun addToCart(item: ProductWithStock) {
        _uiState.update { state ->
            val existingIdx = state.cart.indexOfFirst { it.productWithStock.product.id == item.product.id && it.selectedUnit == null }
            val newCart = if (existingIdx >= 0) {
                state.cart.mapIndexed { idx, row ->
                    if (idx != existingIdx) row
                    else {
                        val currentMilli = runCatching { PricingCalculator.parseMilliUnits(row.quantityText) }.getOrDefault(0L)
                        val nextText = formatCompactQty(currentMilli + 1000L)
                        val total = PricingCalculator.computeLineTotalTzs(nextText, row.unitPriceTzs)
                        row.copy(quantityText = nextText, lineTotalTzs = total)
                    }
                }
            } else {
                val unit = item.product.units.firstOrNull { it.isDefaultSellUnit }
                val price = PricingCalculator.resolveUnitPriceTzs(item.product, unit, state.priceTier)
                state.cart + CartRowUi(
                    rowId = "row-${rowSeq++}",
                    productWithStock = item,
                    selectedUnit = unit,
                    quantityText = "1",
                    unitPriceTzs = price,
                    lineTotalTzs = price,
                )
            }
            reconcileSinglePayment(state.copy(cart = newCart, errorMessage = null))
        }
    }

    fun updateCartQuantity(rowId: String, quantityText: String) {
        _uiState.update { state ->
            val updated = state.cart.map { row ->
                if (row.rowId != rowId) row
                else {
                    val total = runCatching {
                        PricingCalculator.computeLineTotalTzs(quantityText, row.unitPriceTzs)
                    }.getOrDefault(0L)
                    row.copy(quantityText = quantityText, lineTotalTzs = total)
                }
            }
            reconcileSinglePayment(state.copy(cart = updated, errorMessage = null))
        }
    }

    fun updateCartUnit(rowId: String, unit: ProductUnit?) {
        _uiState.update { state ->
            val updated = state.cart.map { row ->
                if (row.rowId != rowId) row
                else {
                    val price = PricingCalculator.resolveUnitPriceTzs(row.productWithStock.product, unit, state.priceTier)
                    val total = runCatching {
                        PricingCalculator.computeLineTotalTzs(row.quantityText, price)
                    }.getOrDefault(0L)
                    row.copy(selectedUnit = unit, unitPriceTzs = price, lineTotalTzs = total)
                }
            }
            reconcileSinglePayment(state.copy(cart = updated, errorMessage = null))
        }
    }

    fun removeCartRow(rowId: String) {
        _uiState.update { state ->
            reconcileSinglePayment(state.copy(cart = state.cart.filterNot { it.rowId == rowId }))
        }
    }

    fun updateDiscountText(text: String) {
        _uiState.update { state ->
            reconcileSinglePayment(state.copy(discountText = text.filter { it.isDigit() }))
        }
    }

    fun addPaymentRow() {
        _uiState.update { state ->
            val next = PaymentRowUi("pay-${rowSeq++}", PaymentMethod.MOBILE_MONEY, "M-Pesa", "0")
            state.copy(payments = state.payments + next)
        }
    }

    fun updatePaymentRow(id: String, method: PaymentMethod, provider: String, amountText: String) {
        _uiState.update { state ->
            state.copy(
                payments = state.payments.map { row ->
                    if (row.id == id) row.copy(method = method, provider = provider, amountText = amountText.filter { it.isDigit() })
                    else row
                }
            )
        }
    }

    fun removePaymentRow(id: String) {
        _uiState.update { state ->
            if (state.payments.size <= 1) state
            else state.copy(payments = state.payments.filterNot { it.id == id })
        }
    }

    fun completeSale() {
        val state = _uiState.value
        scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val lines = state.cart.map {
                    CartLineInput(
                        product = it.productWithStock.product,
                        selectedUnit = it.selectedUnit,
                        quantityText = it.quantityText,
                    )
                }
                val payments = state.payments.map {
                    PaymentLineInput(
                        method = it.method,
                        provider = it.provider.takeIf { p -> it.method == PaymentMethod.MOBILE_MONEY && p.isNotBlank() },
                        amountTzs = it.amountText.toLongOrNull() ?: 0L,
                    )
                }
                val sale = salesRepo.completeOfflineSale(
                    lines = lines,
                    priceTier = state.priceTier,
                    discountAmountTzs = state.discountTzs,
                    payments = payments,
                    customerId = state.selectedCustomer?.id,
                    patientName = state.patientName,
                    prescriberName = state.prescriberName,
                    prescriptionRef = state.prescriptionRef,
                )
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        cart = emptyList(),
                        selectedCustomer = null,
                        patientName = "",
                        prescriberName = "",
                        prescriptionRef = "",
                        discountText = "0",
                        payments = listOf(PaymentRowUi("pay-${rowSeq++}", PaymentMethod.CASH, "", "0")),
                        lastCompletedSale = sale,
                        statusMessage = "Sale ${sale.receiptNumber} saved offline (${sale.totalAmount} TZS).",
                    )
                }
                triggerSync()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = t.message ?: "Failed to complete sale.") }
            }
        }
    }

    fun recordStockIn(
        productId: String,
        quantityText: String,
        unitCostText: String,
        supplier: String,
        reason: String,
        batchNumber: String = "",
        expiryDate: String = "",
    ) {
        val session = _uiState.value.session ?: return
        scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                catalogRepo.recordStockIn(
                    shopId = session.shopId,
                    shopType = session.shopType,
                    userId = session.userId,
                    role = session.role,
                    productId = productId,
                    quantityText = quantityText,
                    unitCostTzs = unitCostText.trim().toLongOrNull(),
                    supplierName = supplier,
                    reason = reason,
                    batchNumber = batchNumber,
                    expiryDateYmd = expiryDate,
                )
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = "Stock-in recorded locally and queued for sync.")
                }
                triggerSync()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = t.message ?: "Failed to record stock-in.") }
            }
        }
    }

    fun createCustomer(name: String, phone: String, notes: String) {
        val session = _uiState.value.session ?: return
        scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val created = customersRepo.createCustomer(session.shopId, name, phone, notes)
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = "Customer '${created.name}' added locally.")
                }
                triggerSync()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = t.message ?: "Failed to add customer.") }
            }
        }
    }

    fun recordCreditPayment(customerId: String, method: PaymentMethod, provider: String, amountText: String, reason: String) {
        val session = _uiState.value.session ?: return
        scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val amount = amountText.trim().toLongOrNull() ?: 0L
                customersRepo.recordCreditPayment(
                    shopId = session.shopId,
                    userId = session.userId,
                    customerId = customerId,
                    method = method,
                    provider = provider,
                    amountTzs = amount,
                    reason = reason,
                )
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = "Credit payment of $amount TZS recorded.")
                }
                triggerSync()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = t.message ?: "Failed to record credit payment.") }
            }
        }
    }

    fun openCustomerStatement(customer: Customer) {
        val session = _uiState.value.session ?: return
        scope.launch(Dispatchers.IO) {
            val rows = customersRepo.getCustomerStatement(session.shopId, customer.id)
            _uiState.update { it.copy(statementCustomer = customer, statementRows = rows) }
        }
    }

    fun closeCustomerStatement() {
        _uiState.update { it.copy(statementCustomer = null, statementRows = emptyList()) }
    }

    fun recordExpense(category: String, amountText: String, note: String) {
        val session = _uiState.value.session ?: return
        scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val amount = amountText.trim().toLongOrNull() ?: 0L
                expensesRepo.recordExpense(
                    shopId = session.shopId,
                    userId = session.userId,
                    role = session.role,
                    category = category,
                    amountTzs = amount,
                    note = note,
                )
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = "Expense of $amount TZS saved locally.")
                }
                triggerSync()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = t.message ?: "Failed to record expense.") }
            }
        }
    }

    fun changeReportDate(dateYmd: String) {
        val session = _uiState.value.session ?: return
        _uiState.update { it.copy(reportDateYmd = dateYmd) }
        scope.launch(Dispatchers.IO) {
            refreshDailyReport(session)
        }
    }

    fun exportDailyReportCsv() {
        val report = _uiState.value.dailyReport ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val dir = File(System.getProperty("user.home"), ".shop-manager/reports")
                dir.mkdirs()
                val file = File(dir, "daily-report-${report.shopCode}-${report.date}.csv")
                val csv = buildString {
                    appendLine("shop_code,date,gross_sales_tzs,voids_total_tzs,net_sales_tzs,cogs_tzs,gross_profit_tzs,expenses_total_tzs,net_profit_tzs,cash_collected_tzs,mobile_money_collected_tzs,credit_given_tzs,credit_collected_tzs,sales_count,void_count")
                    appendLine("${report.shopCode},${report.date},${report.grossSales},${report.voidsTotal},${report.netSales},${report.cogs},${report.grossProfit},${report.expensesTotal},${report.netProfit},${report.cashCollected},${report.mobileMoneyCollected},${report.creditGiven},${report.creditCollected},${report.salesCount},${report.voidCount}")
                }
                file.writeText(csv)
                _uiState.update { it.copy(statusMessage = "Exported report to ${file.absolutePath}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "Export failed: ${t.message}") }
            }
        }
    }

    fun exportLocalDatabaseBackup() {
        scope.launch(Dispatchers.IO) {
            try {
                val dir = File(System.getProperty("user.home"), ".shop-manager/backups")
                val stamp = Clock.System.now().toEpochMilliseconds()
                val file = File(dir, "shop-manager-backup-$stamp.db")
                db.exportBackupTo(file.absolutePath)
                _uiState.update { it.copy(statusMessage = "Local backup saved to ${file.absolutePath}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "Backup failed: ${t.message}") }
            }
        }
    }

    fun voidSale(saleId: String, reason: String) {
        scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val rev = salesRepo.voidOfflineSale(saleId, reason)
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = "Void recorded: ${rev.receiptNumber}.")
                }
                triggerSync()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = t.message ?: "Failed to void sale.") }
            }
        }
    }

    fun clearLastReceipt() {
        _uiState.update { it.copy(lastCompletedSale = null) }
    }

    private fun reconcileSinglePayment(state: DesktopUiState): DesktopUiState {
        if (state.payments.size != 1) return state
        val single = state.payments.first()
        return state.copy(payments = listOf(single.copy(amountText = state.totalTzs.toString())))
    }

    private fun filterProducts(products: List<ProductWithStock>, query: String): List<ProductWithStock> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return products
        return products.filter {
            it.product.name.lowercase().contains(q) ||
                it.product.sku.lowercase().contains(q) ||
                (it.product.barcode?.lowercase()?.contains(q) == true)
        }
    }

    private fun formatCompactQty(milli: Long): String {
        val whole = milli / 1000L
        val rem = milli % 1000L
        return if (rem == 0L) whole.toString() else PricingCalculator.formatMilliUnits(milli)
    }

    companion object {
        private val DAR_TZ = TimeZone.of("Africa/Dar_es_Salaam")

        fun todayDarYmd(): String {
            val local = Clock.System.now().toLocalDateTime(DAR_TZ)
            return "%04d-%02d-%02d".format(local.year, local.monthNumber, local.dayOfMonth)
        }

        fun formatDarTimestamp(isoUtc: String?): String {
            if (isoUtc.isNullOrBlank()) return "Never"
            return runCatching {
                val local = Instant.parse(isoUtc).toLocalDateTime(DAR_TZ)
                "%04d-%02d-%02d %02d:%02d:%02d EAT".format(
                    local.year,
                    local.monthNumber,
                    local.dayOfMonth,
                    local.hour,
                    local.minute,
                    local.second,
                )
            }.getOrDefault(isoUtc)
        }
    }
}
