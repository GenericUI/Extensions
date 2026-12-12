package com.nexustools.genericui.ext.pushnotifications

/**
 * Event dispatched when a user taps a notification or one of its [PushNotificationAction] buttons.
 */
data class PushActionEvent(
    val actionId: String,
    val categoryId: String?,
    val notificationId: String?,
    val data: Map<String, String>
)
