package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.component.system.Notification
import com.nexustools.genericui.component.system.NotificationChannel
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl

/**
 * Server-side [NotificationManagerNativeImpl].
 */
class RemoteNotificationManagerNativeImpl : NotificationManagerNativeImpl {
    override fun registerChannel(channel: NotificationChannel) {}
    override fun showNotification(notification: Notification, onActionClicked: ((String) -> Unit)?) {}
    override fun cancelNotification(notificationId: String) {}
    override fun dispose() {}
}
