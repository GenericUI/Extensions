package com.nexustools.genericui.ext.canvas3d.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Companion WebView integration entry point for `:extensions:graphics:canvas3d:webview`.
 *
 * Calling [register] installs [Canvas3DWebViewFeaturePlugin] into [WebViewFeaturePluginRegistry]
 * so desktop WebView workers enable `WebGLRenderingContext`, `WebGL2RenderingContext`, and
 * `<canvas>` 3D backing contexts when `webgl` capability is enabled.
 */
object Canvas3DWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(Canvas3DWebViewFeaturePlugin)
    }

    fun unregister() {
        WebViewFeaturePluginRegistry.unregister(Canvas3DWebViewFeaturePlugin.pluginId)
    }
}
