package com.shopmanager.android.data

import com.shopmanager.shared.model.NotificationSettings
import com.shopmanager.shared.model.OwnerDashboardResponse
import com.shopmanager.shared.model.OwnerNotificationItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class CachedOwnerState(
    val baseUrl: String = "",
    val token: String = "",
    val userName: String = "",
    val dashboard: OwnerDashboardResponse? = null,
    val notifications: List<OwnerNotificationItem> = emptyList(),
    val settings: NotificationSettings = NotificationSettings(),
)

interface OwnerStateStorage {
    fun load(): CachedOwnerState
    fun save(state: CachedOwnerState)
    fun clear()
}

class FileOwnerStateStorage(private val file: File) : OwnerStateStorage {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun load(): CachedOwnerState {
        if (!file.exists()) return CachedOwnerState()
        return runCatching {
            json.decodeFromString<CachedOwnerState>(file.readText())
        }.getOrDefault(CachedOwnerState())
    }

    override fun save(state: CachedOwnerState) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(state))
    }

    override fun clear() {
        if (file.exists()) file.delete()
    }
}
