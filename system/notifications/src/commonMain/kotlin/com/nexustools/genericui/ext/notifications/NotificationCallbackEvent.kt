package com.nexustools.genericui.ext.notifications

/**
 * Typed platform interaction callback event forwarded by native desktop notification drivers to
 * [DesktopNotificationsProvider].
 */
data class NotificationCallbackEvent(
    val kind: NotificationInteractionKind,
    val actionId: String? = null
)
