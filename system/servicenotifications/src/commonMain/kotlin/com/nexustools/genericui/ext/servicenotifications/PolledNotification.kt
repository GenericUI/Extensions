package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.ext.notifications.LocalNotification
import com.nexustools.genericui.resources.ResourceID

/**
 * Notification payload returned by a consumer [NotificationPoller] and delivered through
 * `:extensions:system:notifications` (`NotificationProvider`).
 */
data class PolledNotification(
    val id: String,
    val title: String,
    val body: String,
    val channelId: String = DEFAULT_CHANNEL_ID,
    val groupKey: String? = null,
    val cursorToken: String? = null,
    val timestampEpochMs: Long? = null,
    val icon: ResourceID? = null,
    val actions: List<PolledNotificationAction> = emptyList(),
    val payload: Map<String, String> = emptyMap(),
    val tag: String? = null,
    val iconUrl: String? = null,
    val badgeUrl: String? = null,
    val silent: Boolean = false,
    val requireInteraction: Boolean = false,
    val renotify: Boolean = false
) {
    fun toLocalNotification(): LocalNotification = LocalNotification(
        id = id,
        title = title,
        body = body,
        channelId = channelId,
        tag = tag,
        groupKey = groupKey,
        timestampEpochMs = timestampEpochMs,
        icon = icon,
        iconUrl = iconUrl,
        badgeUrl = badgeUrl,
        silent = silent,
        requireInteraction = requireInteraction,
        renotify = renotify,
        actions = actions.map { it.toNotificationAction() },
        payload = payload
    )

    companion object {
        const val DEFAULT_CHANNEL_ID: String = "genericui.notifications.default"
    }
}
