package com.nexustools.genericui.ext.payments.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:system:payments:webview`.
 *
 * Registers [PaymentsWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `PaymentRequest`, `PaymentResponse`,
 * `PaymentAddress`, `PaymentRequestUpdateEvent`, and `PaymentMethodChangeEvent` backed by
 * [com.nexustools.genericui.ext.payments.PaymentRequestManager].
 */
object PaymentsWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(PaymentsWebViewFeaturePlugin())
    }
}
