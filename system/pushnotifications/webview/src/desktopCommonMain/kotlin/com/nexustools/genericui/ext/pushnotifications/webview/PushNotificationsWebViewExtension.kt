package com.nexustools.genericui.ext.pushnotifications.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:system:pushnotifications:webview`.
 *
 * Registers [PushNotificationsWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so
 * desktop `:extensions:ui:webview` workers expose the W3C Push API (`PushManager`,
 * `ServiceWorkerRegistration.prototype.pushManager`, `PushSubscription`,
 * `PushSubscriptionOptions`, `PushMessageData`, and `PushEvent`) backed by
 * [com.nexustools.genericui.ext.pushnotifications.PushNotifications].
 */
object PushNotificationsWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(PushNotificationsWebViewFeaturePlugin())
    }
}
