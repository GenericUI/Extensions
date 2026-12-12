package com.nexustools.genericui.ext.pushnotifications

/**
 * Named notification category grouping interactive [PushNotificationAction] buttons.
 */
data class PushNotificationCategory(
    val id: String,
    val actions: List<PushNotificationAction>
)
