package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus

/**
 * Platform backend contract for displaying, dismissing, and querying permissions for local
 * notifications without background service worker dependencies.
 */
interface NotificationProvider {
    val isSupported: Boolean
    val backendTarget: BackendTarget?

    fun permissionStatus(): PermissionStatus

    suspend fun requestPermission(): PermissionStatus

    fun ensureChannel(channel: LocalNotificationChannel)

    fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)? = null
    )

    fun dismissNotification(notificationId: String)

    fun dismissAllNotifications()
}
