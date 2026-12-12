package com.nexustools.genericui.ext.notifications

/**
 * Global configuration options for `:extensions:system:notifications`.
 */
data class NotificationOptions(
    val defaultChannelId: String = LocalNotification.DEFAULT_CHANNEL_ID,
    val defaultChannelName: String = "Notifications"
)
