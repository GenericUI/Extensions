package com.nexustools.genericui.ext.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge

/**
 * Android [BroadcastReceiver] routing notification clicks, action button taps, and dismissals
 * through [AndroidNotificationDispatcher] and [NotificationsExtension.dispatchGlobalInteraction].
 */
class AndroidNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val safeIntent = intent ?: return
        val notificationId = safeIntent.getStringExtra(EXTRA_NOTIFICATION_ID)?.trim().orEmpty()
        if (notificationId.isEmpty()) return

        val kind = when (safeIntent.action) {
            ACTION_CLICK -> NotificationInteractionKind.CLICKED
            ACTION_BUTTON -> NotificationInteractionKind.ACTION
            ACTION_DISMISS -> NotificationInteractionKind.DISMISSED
            else -> NotificationInteractionKind.entries.firstOrNull {
                it.name == safeIntent.getStringExtra(EXTRA_INTERACTION_KIND)
            } ?: NotificationInteractionKind.CLICKED
        }

        val actionId = safeIntent.getStringExtra(EXTRA_ACTION_ID)?.takeIf { it.isNotBlank() }
        val opensApp = safeIntent.getBooleanExtra(EXTRA_OPENS_APP, false)
        val payloadBundle = safeIntent.getBundleExtra(EXTRA_PAYLOAD_BUNDLE)
        val payload = linkedMapOf<String, String>()
        if (payloadBundle != null) {
            for (key in payloadBundle.keySet()) {
                val value = payloadBundle.getString(key)
                if (value != null) {
                    payload[key] = value
                }
            }
        }

        if (opensApp && context != null) {
            val launchIntent = AndroidExtensionRuntimeBridge.resolveMainActivityLaunchIntent(context).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                if (actionId != null) {
                    putExtra(EXTRA_ACTION_ID, actionId)
                }
            }
            context.startActivity(launchIntent)
        }

        AndroidNotificationDispatcher.dispatch(
            notificationId = notificationId,
            kind = kind,
            event = NotificationInteractionEvent(
                notificationId = notificationId,
                actionId = actionId,
                payload = payload
            )
        )
    }

    companion object {
        const val ACTION_CLICK: String =
            "com.nexustools.genericui.ext.notifications.ACTION_CLICK"
        const val ACTION_BUTTON: String =
            "com.nexustools.genericui.ext.notifications.ACTION_BUTTON"
        const val ACTION_DISMISS: String =
            "com.nexustools.genericui.ext.notifications.ACTION_DISMISS"
        const val EXTRA_NOTIFICATION_ID: String =
            "com.nexustools.genericui.ext.notifications.EXTRA_NOTIFICATION_ID"
        const val EXTRA_INTERACTION_KIND: String =
            "com.nexustools.genericui.ext.notifications.EXTRA_INTERACTION_KIND"
        const val EXTRA_ACTION_ID: String =
            "com.nexustools.genericui.ext.notifications.EXTRA_ACTION_ID"
        const val EXTRA_OPENS_APP: String =
            "com.nexustools.genericui.ext.notifications.EXTRA_OPENS_APP"
        const val EXTRA_PAYLOAD_BUNDLE: String =
            "com.nexustools.genericui.ext.notifications.EXTRA_PAYLOAD_BUNDLE"
    }
}
