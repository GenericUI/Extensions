package com.nexustools.genericui.ext.notifications

/**
 * Local notification channel / category descriptor (Android O+ NotificationChannel, desktop
 * urgency/importance category, and Apple thread grouping).
 */
data class LocalNotificationChannel(
    val id: String,
    val name: String,
    val description: String = "",
    val highImportance: Boolean = false,
    val showBadge: Boolean = true,
    val enableVibration: Boolean = true
)
