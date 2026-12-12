package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.ext.notifications.NotificationAction

/**
 * Interactive action button displayed on a [PolledNotification].
 */
data class PolledNotificationAction(
    val id: String,
    val title: String,
    val opensApp: Boolean = false,
    val iconUrl: String? = null
) {
    fun toNotificationAction(): NotificationAction = NotificationAction(
        id = id,
        title = title,
        iconUrl = iconUrl,
        opensApp = opensApp
    )
}
