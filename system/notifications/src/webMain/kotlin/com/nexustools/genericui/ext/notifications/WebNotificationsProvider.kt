package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Web (`js` / `wasmJs`) [NotificationProvider] dispatching notifications via browser
 * `window.Notification` or `ServiceWorkerRegistration.showNotification(...)`.
 */
internal class WebNotificationsProvider : NotificationProvider {

    private val channels = linkedMapOf<String, LocalNotificationChannel>()
    private val activeIdByTag = linkedMapOf<String, String>()

    override val isSupported: Boolean
        get() = WebNotificationInterop.isNotificationApiAvailable()

    override val backendTarget: BackendTarget = BackendTarget.Web

    override fun permissionStatus(): PermissionStatus {
        if (!isSupported) return PermissionStatus.NOT_APPLICABLE
        return mapPermissionString(WebNotificationInterop.getPermissionState())
    }

    override suspend fun requestPermission(): PermissionStatus {
        if (!isSupported) {
            throw NotificationsUnsupportedException(
                backendName = BackendTarget.Web.displayName,
                message = "Browser Notification API is not available in this environment."
            )
        }
        val raw = suspendCancellableCoroutine<String> { cont ->
            WebNotificationInterop.requestPermission { resolved ->
                if (cont.isActive) {
                    cont.resume(resolved)
                }
            }
        }
        return mapPermissionString(raw)
    }

    override fun ensureChannel(channel: LocalNotificationChannel) {
        channels[channel.id] = channel
    }

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        if (!isSupported) {
            throw NotificationsUnsupportedException(
                backendName = BackendTarget.Web.displayName,
                message = "Browser Notification / ServiceWorkerRegistration.showNotification API is not available in this environment."
            )
        }
        val permission = WebNotificationInterop.getPermissionState()
        if (permission == "denied") {
            throw NotificationsUnsupportedException(
                backendName = BackendTarget.Web.displayName,
                message = "Web notification permission has been denied for notification '${notification.id}'."
            )
        }

        val explicitTag = notification.tag?.takeIf { it.isNotBlank() }
        if (explicitTag != null) {
            val prevId = activeIdByTag.put(explicitTag, notification.id)
            if (prevId != null && prevId != notification.id) {
                WebNotificationInterop.dismissNotification(prevId)
            }
        }
        val resolvedTag = explicitTag ?: notification.id
        val actionsJson = buildActionsJson(notification.actions)
        val iconUrl = notification.iconUrl?.takeIf { it.isNotBlank() }
            ?: notification.icon?.getUrl().orEmpty()
        val badgeUrl = notification.badgeUrl.orEmpty()
        val dispatch: (NotificationInteractionKind, NotificationInteractionEvent) -> Unit =
            onInteraction ?: { kind, event ->
                NotificationsExtension.dispatchGlobalInteraction(kind, event)
            }

        val dispatched = WebNotificationInterop.showNotification(
            id = notification.id,
            title = notification.title,
            body = notification.body,
            tag = resolvedTag,
            iconUrl = iconUrl,
            badgeUrl = badgeUrl,
            silent = notification.silent,
            requireInteraction = notification.requireInteraction,
            renotify = notification.renotify,
            dir = notification.dir,
            lang = notification.lang,
            channelId = notification.channelId,
            actionsJson = actionsJson,
            onClicked = {
                dispatch(
                    NotificationInteractionKind.CLICKED,
                    NotificationInteractionEvent(
                        notificationId = notification.id,
                        actionId = null,
                        payload = notification.payload
                    )
                )
            },
            onActionClicked = { actionId ->
                dispatch(
                    NotificationInteractionKind.ACTION,
                    NotificationInteractionEvent(
                        notificationId = notification.id,
                        actionId = actionId,
                        payload = notification.payload
                    )
                )
            },
            onDismissed = {
                if (explicitTag != null && activeIdByTag[explicitTag] == notification.id) {
                    activeIdByTag.remove(explicitTag)
                }
                dispatch(
                    NotificationInteractionKind.DISMISSED,
                    NotificationInteractionEvent(
                        notificationId = notification.id,
                        actionId = null,
                        payload = notification.payload
                    )
                )
            },
            onError = { reason ->
                throw IllegalStateException("Web notification '${notification.id}' failed: $reason")
            }
        )
        if (!dispatched) {
            throw NotificationsUnsupportedException(
                backendName = BackendTarget.Web.displayName,
                message = "Failed to dispatch web notification '${notification.id}'."
            )
        }
    }

    override fun dismissNotification(notificationId: String) {
        if (!isSupported) return
        activeIdByTag.entries.removeAll { it.value == notificationId }
        WebNotificationInterop.dismissNotification(notificationId)
    }

    override fun dismissAllNotifications() {
        if (!isSupported) return
        activeIdByTag.clear()
        WebNotificationInterop.dismissAllNotifications()
    }

    private fun mapPermissionString(raw: String): PermissionStatus =
        when (raw.trim().lowercase()) {
            "granted" -> PermissionStatus.GRANTED
            "denied" -> PermissionStatus.DENIED
            "default", "prompt" -> PermissionStatus.PROMPT_REQUIRED
            else -> PermissionStatus.NOT_APPLICABLE
        }

    private fun buildActionsJson(actions: List<NotificationAction>): String {
        if (actions.isEmpty()) return "[]"
        val sb = StringBuilder("[")
        actions.forEachIndexed { index, action ->
            if (index > 0) sb.append(',')
            sb.append("{\"action\":\"").append(escapeJson(action.id))
            sb.append("\",\"title\":\"").append(escapeJson(action.title)).append("\"")
            if (!action.iconUrl.isNullOrBlank()) {
                sb.append(",\"icon\":\"").append(escapeJson(action.iconUrl)).append("\"")
            }
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    private fun escapeJson(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
