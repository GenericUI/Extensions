package com.nexustools.genericui.ext.pushnotifications

/**
 * Interactive action button registered inside a [PushNotificationCategory].
 */
data class PushNotificationAction(
    val id: String,
    val title: String,
    val destructive: Boolean = false,
    val foreground: Boolean = false
)
