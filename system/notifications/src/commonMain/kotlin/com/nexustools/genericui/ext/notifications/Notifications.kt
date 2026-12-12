package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.PermissionStatus

/**
 * Consumer-facing facade for `:extensions:system:notifications` local notifications across Desktop,
 * Android, iOS/iPadOS, and Web.
 */
object Notifications {

    val isSupported: Boolean
        get() = NotificationsExtension.isSupported

    fun permissionStatus(): PermissionStatus =
        NotificationsExtension.currentProvider().permissionStatus()

    suspend fun requestPermission(): PermissionStatus =
        requireSupported().requestPermission()

    fun ensureChannel(channel: LocalNotificationChannel) {
        require(channel.id.isNotBlank()) { "LocalNotificationChannel.id must not be blank." }
        requireSupported().ensureChannel(channel)
    }

    fun ensureChannel(
        channelId: String,
        channelName: String,
        highImportance: Boolean = false
    ) {
        ensureChannel(
            LocalNotificationChannel(
                id = channelId,
                name = channelName,
                highImportance = highImportance
            )
        )
    }

    fun show(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)? = null
    ) {
        require(notification.id.isNotBlank()) { "LocalNotification.id must not be blank." }
        val provider = requireSupported()
        val opts = NotificationsExtension.options
        val effective = if (notification.channelId.isBlank()) {
            notification.copy(channelId = opts.defaultChannelId)
        } else {
            notification
        }
        if (effective.channelId == opts.defaultChannelId) {
            provider.ensureChannel(
                LocalNotificationChannel(
                    id = opts.defaultChannelId,
                    name = opts.defaultChannelName
                )
            )
        }
        provider.showNotification(effective) { kind, event ->
            onInteraction?.invoke(kind, event)
            NotificationsExtension.dispatchGlobalInteraction(kind, event)
        }
    }

    fun dismiss(notificationId: String) {
        require(notificationId.isNotBlank()) { "notificationId must not be blank." }
        requireSupported().dismissNotification(notificationId)
    }

    fun dismissAll() {
        requireSupported().dismissAllNotifications()
    }

    fun addInteractionListener(
        listener: (NotificationInteractionKind, NotificationInteractionEvent) -> Unit
    ): Disposable = NotificationsExtension.addInteractionListener(listener)

    fun removeInteractionListener(
        listener: (NotificationInteractionKind, NotificationInteractionEvent) -> Unit
    ) {
        NotificationsExtension.removeInteractionListener(listener)
    }

    private fun requireSupported(): NotificationProvider {
        val provider = NotificationsExtension.currentProvider()
        if (!provider.isSupported) {
            val backend = provider.backendTarget?.displayName
                ?: GenericUI.activeFactory?.backendTarget?.displayName
                ?: "Unknown"
            throw NotificationsUnsupportedException(backend)
        }
        return provider
    }
}
