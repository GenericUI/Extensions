package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:system:serviceworker:webview`.
 *
 * Registers [ServiceWorkerWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `navigator.serviceWorker` (`ServiceWorkerContainer`,
 * `ServiceWorkerRegistration`, `ServiceWorker`) and `window.caches` (`CacheStorage`, `Cache`)
 * wired to [com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension] and origin-scoped NJS execution.
 */
object ServiceWorkerWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(ServiceWorkerWebViewFeaturePlugin())
    }
}
