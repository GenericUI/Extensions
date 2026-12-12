package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.resources.ResourceResolver

/**
 * Shared self-contained desktop [NotificationProvider] base for JVM Swing, Win32, and Linux D-Bus
 * backends inside `:extensions:system:notifications`.
 *
 * Manages channels, active notification identifiers, tag-based replacement, and typed
 * [NotificationCallbackEvent] dispatch completely independently of `GenericUI.activeFactory`.
 */
internal abstract class DesktopNotificationsProvider(
    private val defaultBackendTarget: BackendTarget,
    private val supportChecker: () -> Boolean = { true }
) : NotificationProvider {

    protected val lock: NotificationsLock = NotificationsLock()
    private val channels = linkedMapOf<String, LocalNotificationChannel>()
    private val activeIds = linkedSetOf<String>()
    private val activeIdByTag = linkedMapOf<String, String>()

    override val isSupported: Boolean
        get() = supportChecker()

    override val backendTarget: BackendTarget
        get() = GenericUI.activeFactory?.backendTarget ?: defaultBackendTarget

    override fun permissionStatus(): PermissionStatus =
        if (isSupported) PermissionStatus.GRANTED else PermissionStatus.NOT_APPLICABLE

    override suspend fun requestPermission(): PermissionStatus =
        permissionStatus()

    override fun ensureChannel(channel: LocalNotificationChannel) {
        lock.withLock {
            channels[channel.id] = channel
        }
        onEnsureChannel(channel)
    }

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        if (!isSupported) {
            throw NotificationsUnsupportedException(backendTarget.displayName)
        }
        var replacedPrevId: String? = null
        val channel = lock.withLock {
            val tag = notification.tag?.takeIf { it.isNotBlank() }
            if (tag != null) {
                val prevId = activeIdByTag.put(tag, notification.id)
                if (prevId != null && prevId != notification.id) {
                    activeIds.remove(prevId)
                    replacedPrevId = prevId
                }
            }
            activeIds.add(notification.id)
            channels[notification.channelId]
        }

        replacedPrevId?.let { oldId ->
            onDismissNotification(oldId)
        }

        val resolvedIcon = notification.icon?.let { icon ->
            ResourceResolver.getUrl(icon).ifBlank { icon.canonicalRelativePath }
        } ?: notification.iconUrl?.takeIf { it.isNotBlank() }

        onShowNotification(
            notification = notification,
            resolvedIcon = resolvedIcon,
            channel = channel
        ) { callbackEvent ->
            val resolvedActionId = if (
                callbackEvent.kind == NotificationInteractionKind.ACTION &&
                callbackEvent.actionId != null
            ) {
                callbackEvent.actionId
            } else {
                null
            }
            val resolvedKind = if (
                callbackEvent.kind == NotificationInteractionKind.ACTION &&
                resolvedActionId == null
            ) {
                NotificationInteractionKind.CLICKED
            } else {
                callbackEvent.kind
            }
            if (resolvedKind == NotificationInteractionKind.DISMISSED) {
                lock.withLock {
                    activeIds.remove(notification.id)
                    val tag = notification.tag?.takeIf { it.isNotBlank() }
                    if (tag != null && activeIdByTag[tag] == notification.id) {
                        activeIdByTag.remove(tag)
                    }
                }
            }
            val event = NotificationInteractionEvent(
                notificationId = notification.id,
                actionId = resolvedActionId,
                payload = notification.payload
            )
            if (onInteraction != null) {
                onInteraction(resolvedKind, event)
            } else {
                NotificationsExtension.dispatchGlobalInteraction(resolvedKind, event)
            }
        }
    }

    override fun dismissNotification(notificationId: String) {
        if (!isSupported) {
            throw NotificationsUnsupportedException(backendTarget.displayName)
        }
        lock.withLock {
            activeIds.remove(notificationId)
            activeIdByTag.entries.removeAll { it.value == notificationId }
        }
        onDismissNotification(notificationId)
    }

    override fun dismissAllNotifications() {
        if (!isSupported) {
            throw NotificationsUnsupportedException(backendTarget.displayName)
        }
        val snapshot = lock.withLock {
            val ids = activeIds.toList()
            activeIds.clear()
            activeIdByTag.clear()
            ids
        }
        for (id in snapshot) {
            onDismissNotification(id)
        }
    }

    protected open fun onEnsureChannel(channel: LocalNotificationChannel) {}

    protected abstract fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    )

    protected abstract fun onDismissNotification(notificationId: String)
}
