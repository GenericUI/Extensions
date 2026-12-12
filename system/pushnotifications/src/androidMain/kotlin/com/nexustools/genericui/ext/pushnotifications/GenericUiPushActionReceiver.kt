package com.nexustools.genericui.ext.pushnotifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge

/**
 * Headless [BroadcastReceiver] handling interactive push notification action buttons without
 * launching an Activity unless `foreground = true` was specified on the action.
 */
class GenericUiPushActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PUSH_NOTIFICATION_ACTION) {
            return
        }
        AndroidPushHandlerBootstrap.ensureHeadlessInitialized(context)

        val actionId = intent.getStringExtra(EXTRA_ACTION_ID)?.takeIf { it.isNotBlank() }
            ?: return
        val categoryId = intent.getStringExtra(EXTRA_CATEGORY_ID)?.takeIf { it.isNotBlank() }
        val notificationId = intent.getStringExtra(EXTRA_NOTIFICATION_ID)?.takeIf { it.isNotBlank() }
        val foreground = intent.getBooleanExtra(EXTRA_FOREGROUND, false)
        val data = extractDataMap(intent)

        PushNotificationsExtension.dispatchAction(
            PushActionEvent(
                actionId = actionId,
                categoryId = categoryId,
                notificationId = notificationId,
                data = data
            )
        )

        if (foreground) {
            val launchIntent = AndroidExtensionRuntimeBridge.resolveMainActivityLaunchIntent(context).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_ACTION_ID, actionId)
                if (categoryId != null) putExtra(EXTRA_CATEGORY_ID, categoryId)
                if (notificationId != null) putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            context.startActivity(launchIntent)
        }
    }

    private fun extractDataMap(intent: Intent): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val nested: Bundle? = intent.getBundleExtra(EXTRA_DATA_BUNDLE)
        if (nested != null) {
            for (key in nested.keySet()) {
                val value = nested.getString(key) ?: nested.get(key)?.toString()
                if (value != null) {
                    out[key] = value
                }
            }
        }
        val extras = intent.extras
        if (extras != null) {
            for (key in extras.keySet()) {
                if (key in RESERVED_EXTRAS) continue
                val targetKey = key.removePrefix(DATA_KEY_PREFIX)
                if (key.startsWith(DATA_KEY_PREFIX) || !out.containsKey(targetKey)) {
                    val value = extras.getString(key)
                    if (value != null) {
                        out[targetKey] = value
                    }
                }
            }
        }
        return out
    }

    companion object {
        const val ACTION_PUSH_NOTIFICATION_ACTION: String =
            "com.nexustools.genericui.ext.pushnotifications.ACTION_PUSH_NOTIFICATION_ACTION"
        const val EXTRA_ACTION_ID: String =
            "com.nexustools.genericui.ext.pushnotifications.EXTRA_ACTION_ID"
        const val EXTRA_CATEGORY_ID: String =
            "com.nexustools.genericui.ext.pushnotifications.EXTRA_CATEGORY_ID"
        const val EXTRA_NOTIFICATION_ID: String =
            "com.nexustools.genericui.ext.pushnotifications.EXTRA_NOTIFICATION_ID"
        const val EXTRA_FOREGROUND: String =
            "com.nexustools.genericui.ext.pushnotifications.EXTRA_FOREGROUND"
        const val EXTRA_DATA_BUNDLE: String =
            "com.nexustools.genericui.ext.pushnotifications.EXTRA_DATA_BUNDLE"
        private const val DATA_KEY_PREFIX: String = "data."
        private val RESERVED_EXTRAS = setOf(
            EXTRA_ACTION_ID,
            EXTRA_CATEGORY_ID,
            EXTRA_NOTIFICATION_ID,
            EXTRA_FOREGROUND,
            EXTRA_DATA_BUNDLE
        )
    }
}
