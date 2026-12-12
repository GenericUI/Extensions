package com.nexustools.genericui.ext.notifications

/**
 * Event delivered when a user clicks a [LocalNotification], taps one of its action buttons,
 * or dismisses it.
 */
data class NotificationInteractionEvent(
    val notificationId: String,
    val actionId: String? = null,
    val payload: Map<String, String> = emptyMap()
)
