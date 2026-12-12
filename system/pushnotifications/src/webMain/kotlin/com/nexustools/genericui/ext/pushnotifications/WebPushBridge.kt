package com.nexustools.genericui.ext.pushnotifications

/**
 * Browser `Notification` + `ServiceWorkerRegistration.pushManager` interop bridge for `js` and `wasmJs`.
 */
internal expect object WebPushBridge {
    fun isPushSupported(): Boolean
    fun getNotificationPermission(): String
    fun requestNotificationPermission(onResult: (String) -> Unit)
    fun subscribeWebPush(
        vapidPublicKey: String,
        onSuccess: (endpoint: String, p256dh: String, auth: String) -> Unit,
        onError: (String) -> Unit
    )
    fun getCurrentSubscription(
        onResult: (endpoint: String?, p256dh: String?, auth: String?) -> Unit,
        onError: (String) -> Unit
    )
    fun unsubscribeWebPush(
        onResult: (Boolean) -> Unit,
        onError: (String) -> Unit
    )
}
