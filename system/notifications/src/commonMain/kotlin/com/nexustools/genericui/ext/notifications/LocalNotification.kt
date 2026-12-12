package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.resources.ResourceID

/**
 * Local OS/browser notification payload displayed via [Notifications] and [NotificationProvider].
 */
data class LocalNotification(
    val id: String,
    val title: String,
    val body: String,
    val channelId: String = DEFAULT_CHANNEL_ID,
    val tag: String? = null,
    val groupKey: String? = null,
    val timestampEpochMs: Long? = null,
    val icon: ResourceID? = null,
    val iconUrl: String? = null,
    val badgeUrl: String? = null,
    val silent: Boolean = false,
    val requireInteraction: Boolean = false,
    val renotify: Boolean = false,
    val dir: String = "auto",
    val lang: String = "",
    val actions: List<NotificationAction> = emptyList(),
    val payload: Map<String, String> = emptyMap()
) {
    companion object {
        const val DEFAULT_CHANNEL_ID: String = "genericui.notifications.default"
    }
}
