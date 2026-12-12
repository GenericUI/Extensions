package com.nexustools.genericui.ext.notifications

/**
 * Interactive action button attached to a [LocalNotification].
 */
data class NotificationAction(
    val id: String,
    val title: String,
    val iconUrl: String? = null,
    val opensApp: Boolean = true
)
