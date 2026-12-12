package com.nexustools.genericui.ext.notifications.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:system:notifications:webview`.
 *
 * Registers [NotificationsWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `window.Notification` backed by host [com.nexustools.genericui.ext.notifications.Notifications].
 */
object NotificationsWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(NotificationsWebViewFeaturePlugin())
    }
}
