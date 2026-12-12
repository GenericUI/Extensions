package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.ext.notifications.NotificationInteractionEvent

/**
 * Consumer poller contract for non-push background notifications hosted inside a `ServiceWorker`.
 */
interface NotificationPoller {
    suspend fun poll(context: NotificationPollContext): List<PolledNotification>

    suspend fun onNotificationClicked(event: NotificationInteractionEvent) {}

    suspend fun onNotificationAction(event: NotificationInteractionEvent) {}

    suspend fun onNotificationDismissed(event: NotificationInteractionEvent) {}
}
