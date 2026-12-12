package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Registers the `:extensions:media:media:webview` desktop WebView feature plugin
 * ([MediaWebViewFeaturePlugin]) with `:extensions:ui:webview`.
 */
object MediaWebViewExtension {
    val isRegistered: Boolean
        get() = WebViewFeaturePluginRegistry.find(MediaWebViewFeaturePlugin.pluginId) === MediaWebViewFeaturePlugin

    fun register() {
        WebViewFeaturePluginRegistry.register(MediaWebViewFeaturePlugin)
    }

    fun unregister() {
        WebViewFeaturePluginRegistry.unregister(MediaWebViewFeaturePlugin.pluginId)
    }
}
