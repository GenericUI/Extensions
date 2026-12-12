package com.nexustools.genericui.ext.xr.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:graphics:xr:webview`.
 *
 * Registers [XrWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose the W3C WebXR Device API (`navigator.xr` and
 * `XR*` constructors) backed by [com.nexustools.genericui.ext.xr.XrSessionManager].
 */
object XrWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(XrWebViewFeaturePlugin())
    }
}
