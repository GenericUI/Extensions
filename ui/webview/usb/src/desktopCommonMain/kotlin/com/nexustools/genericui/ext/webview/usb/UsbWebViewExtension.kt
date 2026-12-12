package com.nexustools.genericui.ext.webview.usb

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:ui:webview:usb`.
 *
 * Registers [UsbWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `navigator.usb`, `USB`, `USBDevice`,
 * `USBConfiguration`, `USBInterface`, `USBAlternateInterface`, `USBEndpoint`,
 * `USBConnectionEvent`, `USBInTransferResult`, and `USBOutTransferResult` backed by
 * [com.nexustools.knode.usb.UsbManager].
 */
object UsbWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(UsbWebViewFeaturePlugin())
    }
}
