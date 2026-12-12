package com.nexustools.genericui.ext.pushnotifications

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Firebase Cloud Messaging service bridging headless/background and foreground FCM token
 * refreshes and remote messages into [PushNotificationsExtension] and `@MainPushHandler`.
 */
open class GenericUiFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        AndroidPushHandlerBootstrap.ensureHeadlessInitialized(this)
        AndroidPushNotificationsProvider.persistRegistration(this, token)
        PushNotificationsExtension.dispatchTokenRefresh(
            PushRegistration(
                provider = PushProvider.FCM,
                token = token,
                environment = PushEnvironment.PRODUCTION
            )
        )
    }

    override fun onMessageReceived(message: RemoteMessage) {
        AndroidPushHandlerBootstrap.ensureHeadlessInitialized(this)
        val notification = message.notification
        val data = LinkedHashMap<String, String>(message.data.size).apply {
            putAll(message.data)
        }
        val title = notification?.title ?: data["title"]
        val body = notification?.body ?: data["body"]
        val categoryId = data["categoryId"]?.takeIf { it.isNotBlank() }
            ?: notification?.clickAction?.takeIf { it.isNotBlank() }
        val normalized = PushMessage(
            messageId = message.messageId,
            title = title,
            body = body,
            data = data,
            receivedInForeground = isProcessInForeground(),
            categoryId = categoryId
        )
        PushNotificationsExtension.dispatchMessage(normalized)
    }

    private fun isProcessInForeground(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val pid = Process.myPid()
        val processes = am.runningAppProcesses ?: return false
        return processes.any { info ->
            info.pid == pid && info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }
    }
}
