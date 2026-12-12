package com.nexustools.genericui.ext.webview.location

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:ui:webview:location`.
 *
 * Registers [LocationWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `navigator.geolocation`, `DeviceOrientationEvent`,
 * `DeviceMotionEvent`, and the W3C Generic Sensor API backed by
 * [com.nexustools.knode.location.LocationManager].
 */
object LocationWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(LocationWebViewFeaturePlugin())
    }
}
