package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Companion module entrypoint for `:extensions:ui:webview:websockets`.
 *
 * Registers [WebSocketsWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * WebView runtimes expose RFC 6455 `WebSocket` APIs when `capabilities.webSockets` is enabled.
 */
object WebSocketsWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(WebSocketsWebViewFeaturePlugin)
    }
}
