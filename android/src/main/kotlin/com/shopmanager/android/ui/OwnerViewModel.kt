package com.shopmanager.android.ui

import com.shopmanager.android.data.CachedOwnerState
import com.shopmanager.android.data.OwnerStateStorage
import com.shopmanager.shared.model.NotificationSettings
import com.shopmanager.shared.model.OwnerCombinedSummary
import com.shopmanager.shared.model.OwnerDashboardResponse
import com.shopmanager.shared.model.OwnerNotificationItem
import com.shopmanager.shared.model.OwnerShopSummary
import com.shopmanager.shared.network.LoginPayload
import com.shopmanager.shared.network.OwnerTransport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

enum class OwnerTab {
    DASHBOARD,
    INBOX,
    SETTINGS,
}

data class OwnerUiState(
    val isSignedIn: Boolean = false,
    val isDemoMode: Boolean = false,
    val userName: String = "",
    val activeTab: OwnerTab = OwnerTab.DASHBOARD,
    val selectedShopId: Long? = null,
    val dashboard: OwnerDashboardResponse? = null,
    val notifications: List<OwnerNotificationItem> = emptyList(),
    val settings: NotificationSettings = NotificationSettings(),
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
)

class OwnerViewModel(
    private val scope: CoroutineScope,
    private val transport: OwnerTransport,
    private val storage: OwnerStateStorage,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _uiState = MutableStateFlow(OwnerUiState())
    val uiState: StateFlow<OwnerUiState> = _uiState.asStateFlow()

    private var baseUrl: String = ""
    private var token: String = ""

    init {
        val cached = storage.load()
        if (cached.token.isNotBlank()) {
            baseUrl = cached.baseUrl
            token = cached.token
            _uiState.update {
                it.copy(
                    isSignedIn = true,
                    userName = cached.userName,
                    dashboard = cached.dashboard,
                    notifications = cached.notifications,
                    settings = cached.settings,
                )
            }
        }
    }

    fun selectTab(tab: OwnerTab) {
        _uiState.update { it.copy(activeTab = tab, errorMessage = null, statusMessage = null) }
    }

    fun signIn(serverUrl: String, login: String, password: String) {
        scope.launch(ioDispatcher) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val cleanUrl = serverUrl.trim().trimEnd('/')
                val res = transport.login(cleanUrl, LoginPayload(login = login.trim(), password = password))
                baseUrl = cleanUrl
                token = res.token
                _uiState.update {
                    it.copy(
                        isSignedIn = true,
                        isDemoMode = false,
                        userName = res.user.name,
                    )
                }
                refreshAllInternal()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Sign-in failed: ${t.message}") }
            }
        }
    }

    fun startDemoMode() {
        val nowIso = Clock.System.now().toString()
        val demoDashboard = OwnerDashboardResponse(
            date = todayDarYmd(),
            timezone = "Africa/Dar_es_Salaam",
            combined = OwnerCombinedSummary(
                netSales = 640_000L,
                netProfit = 148_500L,
                creditOutstanding = 185_000L,
                lowStockCount = 3,
                nearExpiryCount = 2,
            ),
            shops = listOf(
                OwnerShopSummary(
                    shopId = 1L,
                    shopCode = "HW01",
                    shopName = "Main Hardware & Building Materials",
                    shopType = "hardware",
                    lastSyncAt = nowIso,
                    netSales = 420_000L,
                    netProfit = 92_000L,
                    expensesTotal = 18_000L,
                    creditOutstanding = 150_000L,
                    lowStockCount = 2,
                    nearExpiryCount = 0,
                    salesCount = 14,
                ),
                OwnerShopSummary(
                    shopId = 2L,
                    shopCode = "PH01",
                    shopName = "Main Pharmacy",
                    shopType = "pharmacy",
                    lastSyncAt = nowIso,
                    netSales = 220_000L,
                    netProfit = 56_500L,
                    expensesTotal = 8_000L,
                    creditOutstanding = 35_000L,
                    lowStockCount = 1,
                    nearExpiryCount = 2,
                    salesCount = 29,
                ),
            ),
        )
        val demoNotifications = listOf(
            OwnerNotificationItem(
                id = "n-1",
                shopId = 1L,
                type = "daily_summary",
                title = "HW01 — Daily Summary",
                body = "Sales: 420,000 TZS | Profit: 92,000 TZS | Low stock: 2",
                createdAt = nowIso,
            ),
            OwnerNotificationItem(
                id = "n-2",
                shopId = 2L,
                type = "near_expiry",
                title = "PH01 — Near Expiry Alert",
                body = "2 pharmacy batches expire within 30 days.",
                createdAt = nowIso,
            ),
        )
        _uiState.update {
            it.copy(
                isSignedIn = true,
                isDemoMode = true,
                userName = "Shop Owner (Demo)",
                dashboard = demoDashboard,
                notifications = demoNotifications,
                settings = NotificationSettings(),
                errorMessage = null,
                statusMessage = "Offline demo preview active.",
            )
        }
    }

    fun selectShopFilter(shopId: Long?) {
        _uiState.update { it.copy(selectedShopId = shopId) }
        if (!_uiState.value.isDemoMode) {
            refreshAll()
        }
    }

    fun refreshAll() {
        if (_uiState.value.isDemoMode) return
        scope.launch(ioDispatcher) {
            refreshAllInternal()
        }
    }

    private suspend fun refreshAllInternal() {
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
        try {
            val selectedId = _uiState.value.selectedShopId
            val dash = transport.fetchOwnerDashboard(baseUrl, token, shopId = selectedId)
            val inbox = transport.fetchOwnerNotifications(baseUrl, token)
            val settings = transport.fetchNotificationSettings(baseUrl, token)

            storage.save(
                CachedOwnerState(
                    baseUrl = baseUrl,
                    token = token,
                    userName = _uiState.value.userName,
                    dashboard = dash,
                    notifications = inbox,
                    settings = settings,
                )
            )

            _uiState.update {
                it.copy(
                    isBusy = false,
                    dashboard = dash,
                    notifications = inbox,
                    settings = settings,
                    errorMessage = null,
                )
            }
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(isBusy = false, errorMessage = "Refresh failed (showing cached data): ${t.message}")
            }
        }
    }

    fun markNotificationRead(notificationId: String) {
        if (_uiState.value.isDemoMode) {
            val now = Clock.System.now().toString()
            _uiState.update { state ->
                state.copy(
                    notifications = state.notifications.map {
                        if (it.id == notificationId) it.copy(readAt = now) else it
                    }
                )
            }
            return
        }

        scope.launch(ioDispatcher) {
            try {
                val updated = transport.markNotificationRead(baseUrl, token, notificationId)
                _uiState.update { state ->
                    state.copy(
                        notifications = state.notifications.map { if (it.id == notificationId) updated else it }
                    )
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "Failed to mark read: ${t.message}") }
            }
        }
    }

    fun updateSettings(settings: NotificationSettings) {
        if (_uiState.value.isDemoMode) {
            _uiState.update { it.copy(settings = settings, statusMessage = "Settings updated (demo).") }
            return
        }

        scope.launch(ioDispatcher) {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            try {
                val saved = transport.updateNotificationSettings(baseUrl, token, settings)
                _uiState.update { it.copy(isBusy = false, settings = saved, statusMessage = "Notification preferences saved.") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Failed to save settings: ${t.message}") }
            }
        }
    }

    fun signOut() {
        baseUrl = ""
        token = ""
        storage.clear()
        _uiState.value = OwnerUiState()
    }

    companion object {
        private val DAR_TZ = TimeZone.of("Africa/Dar_es_Salaam")

        fun todayDarYmd(): String {
            val local = Clock.System.now().toLocalDateTime(DAR_TZ)
            return "%04d-%02d-%02d".format(local.year, local.monthNumber, local.dayOfMonth)
        }

        fun formatDarTimestamp(isoUtc: String?): String {
            if (isoUtc.isNullOrBlank()) return "Never synced"
            return runCatching {
                val local = Instant.parse(isoUtc).toLocalDateTime(DAR_TZ)
                "%04d-%02d-%02d %02d:%02d EAT".format(local.year, local.monthNumber, local.dayOfMonth, local.hour, local.minute)
            }.getOrDefault(isoUtc)
        }
    }
}
