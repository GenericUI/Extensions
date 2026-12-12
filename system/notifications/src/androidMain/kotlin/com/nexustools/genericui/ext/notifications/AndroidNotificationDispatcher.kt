package com.nexustools.genericui.ext.notifications

import java.util.concurrent.ConcurrentHashMap

/**
 * In-process callback registry routing Android notification broadcast events from
 * [AndroidNotificationActionReceiver] to active per-notification callbacks or global listeners.
 */
internal object AndroidNotificationDispatcher {

    private val callbacks = ConcurrentHashMap<String, (NotificationInteractionKind, NotificationInteractionEvent) -> Unit>()

    fun register(
        notificationId: String,
        callback: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        if (callback == null) {
            callbacks.remove(notificationId)
        } else {
            callbacks[notificationId] = callback
        }
    }

    fun dispatch(
        notificationId: String,
        kind: NotificationInteractionKind,
        event: NotificationInteractionEvent
    ) {
        val callback = callbacks[notificationId]
        if (kind == NotificationInteractionKind.DISMISSED) {
            callbacks.remove(notificationId)
        }
        if (callback != null) {
            callback.invoke(kind, event)
        } else {
            NotificationsExtension.dispatchGlobalInteraction(kind, event)
        }
    }

    fun clearAll() {
        callbacks.clear()
    }
}
