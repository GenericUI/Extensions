package com.nexustools.genericui.ext.pushnotifications

/**
 * Web (`js` / `wasmJs`) installer for `:extensions:system:pushnotifications`.
 *
 * Configure [vapidPublicKey] (base64url-encoded VAPID application server key) prior to calling
 * [PushNotifications.requestPermissionAndRegister].
 */
object WebPushNotificationsExtension {

    var vapidPublicKey: String? = null

    fun install() {
        PushNotificationsExtension.install(WebPushNotificationsProvider)
    }
}
