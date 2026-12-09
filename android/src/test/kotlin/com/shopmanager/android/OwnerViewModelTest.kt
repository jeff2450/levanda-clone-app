package com.shopmanager.android

import com.shopmanager.android.data.CachedOwnerState
import com.shopmanager.android.data.OwnerStateStorage
import com.shopmanager.android.ui.OwnerViewModel
import com.shopmanager.shared.model.NotificationSettings
import com.shopmanager.shared.model.OwnerCombinedSummary
import com.shopmanager.shared.model.OwnerDashboardResponse
import com.shopmanager.shared.model.OwnerNotificationItem
import com.shopmanager.shared.model.OwnerShopSummary
import com.shopmanager.shared.network.LoginPayload
import com.shopmanager.shared.network.LoginResponse
import com.shopmanager.shared.network.LoginUser
import com.shopmanager.shared.network.OwnerTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OwnerViewModelTest {
    private class InMemoryStorage : OwnerStateStorage {
        var state = CachedOwnerState()
        override fun load(): CachedOwnerState = state
        override fun save(state: CachedOwnerState) { this.state = state }
        override fun clear() { state = CachedOwnerState() }
    }

    private class FakeOwnerTransport : OwnerTransport {
        var settings = NotificationSettings(largeSaleEnabled = false)
        var notifications = mutableListOf(
            OwnerNotificationItem("n1", 1L, "daily_summary", "HW01 Summary", "Sales 100,000 TZS", null, "2026-12-09T17:00:00Z")
        )

        override suspend fun login(baseUrl: String, payload: LoginPayload): LoginResponse =
            LoginResponse("tok-1", LoginUser(1L, "Boss", "owner@shopmanager.local"))

        override suspend fun fetchOwnerDashboard(baseUrl: String, token: String, shopId: Long?, date: String?): OwnerDashboardResponse =
            OwnerDashboardResponse(
                date = "2026-12-09",
                timezone = "Africa/Dar_es_Salaam",
                combined = OwnerCombinedSummary(100_000L, 25_000L, 15_000L, 1, 0),
                shops = listOf(
                    OwnerShopSummary(1L, "HW01", "Hardware", "hardware", "2026-12-09T17:05:00Z", 100_000L, 25_000L, 5_000L, 15_000L, 1, 0, 4)
                ),
            )

        override suspend fun fetchOwnerNotifications(baseUrl: String, token: String): List<OwnerNotificationItem> = notifications

        override suspend fun markNotificationRead(baseUrl: String, token: String, notificationId: String): OwnerNotificationItem {
            val idx = notifications.indexOfFirst { it.id == notificationId }
            val updated = notifications[idx].copy(readAt = "2026-12-09T17:10:00Z")
            notifications[idx] = updated
            return updated
        }

        override suspend fun fetchNotificationSettings(baseUrl: String, token: String): NotificationSettings = settings

        override suspend fun updateNotificationSettings(baseUrl: String, token: String, settings: NotificationSettings): NotificationSettings {
            this.settings = settings
            return settings
        }

        override suspend fun registerDeviceToken(baseUrl: String, token: String, fcmToken: String, deviceName: String?) = Unit
    }

    @Test
    fun sign_in_loads_dashboard_caches_state_marks_read_and_updates_settings() = runBlocking {
        val storage = InMemoryStorage()
        val transport = FakeOwnerTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val vm = OwnerViewModel(scope, transport, storage, Dispatchers.Unconfined)

        vm.signIn("http://127.0.0.1:8000", "owner@shopmanager.local", "password")

        val afterLogin = vm.uiState.value
        assertTrue(afterLogin.isSignedIn)
        assertEquals(100_000L, afterLogin.dashboard?.combined?.netSales)
        assertEquals("HW01", afterLogin.dashboard?.shops?.single()?.shopCode)
        assertEquals(1, afterLogin.notifications.size)
        assertEquals("tok-1", storage.load().token)

        vm.markNotificationRead("n1")
        assertNotNull(vm.uiState.value.notifications.single().readAt)

        vm.updateSettings(NotificationSettings(largeSaleEnabled = true, largeSaleThreshold = 250_000L))
        assertTrue(vm.uiState.value.settings.largeSaleEnabled)
        assertEquals(250_000L, vm.uiState.value.settings.largeSaleThreshold)
    }
}
