package com.shopmanager.shared.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class SyncMutation(
    val id: String,
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    val action: String,
    val payload: JsonObject,
)

@Serializable
data class SyncPushRequest(
    @SerialName("shop_id") val shopId: Long,
    @SerialName("device_code") val deviceCode: String,
    val mutations: List<SyncMutation>,
)

@Serializable
data class SyncRejectedItem(
    val id: String,
    val reason: String,
)

@Serializable
data class SyncPushResponse(
    val accepted: List<String>,
    val duplicates: List<String>,
    val rejected: List<SyncRejectedItem>,
)

@Serializable
data class SyncChangeItem(
    val cursor: Long,
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    val action: String,
    val payload: JsonObject,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class SyncPullResponse(
    val cursor: Long,
    @SerialName("has_more") val hasMore: Boolean,
    val changes: List<SyncChangeItem>,
)

object ReceiptNumberFormatter {
    fun format(shopCode: String, deviceCode: String, sequence: Long): String {
        val padded = sequence.toString().padStart(6, '0')
        return "${shopCode.uppercase()}-${deviceCode.uppercase()}-$padded"
    }
}
