package com.nexustools.genericui.ext.webview.desktop.plugin

/**
 * Ensures all built-in desktop WebView plugins (`canvas2d`, host clipboard, file chooser,
 * and window state control) are registered idempotently in [WebViewFeaturePluginRegistry].
 */
object WebViewCoreFeaturePlugins {
    fun ensureRegistered() {
        WebViewFeaturePluginRegistry.register(Canvas2DWebViewFeaturePlugin)
        WebViewFeaturePluginRegistry.register(WebViewHostClipboardPlugin)
        WebViewFeaturePluginRegistry.register(WebViewFileChooserPlugin)
        WebViewFeaturePluginRegistry.register(WebViewHostWindowPlugin)
    }
}
