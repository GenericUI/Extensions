package com.nexustools.genericui.ext.pushnotifications

/**
 * Headless background handler invoked for push message delivery, notification actions,
 * and token refreshes, including when the application UI process is not active.
 */
interface PushBackgroundHandler {
    fun onPushReceived(message: PushMessage)
    fun onNotificationAction(event: PushActionEvent) {}
    fun onTokenRefreshed(registration: PushRegistration) {}
}
