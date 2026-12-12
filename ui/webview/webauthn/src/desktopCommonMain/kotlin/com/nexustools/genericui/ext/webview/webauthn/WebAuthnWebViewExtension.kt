package com.nexustools.genericui.ext.webview.webauthn

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:ui:webview:webauthn`.
 *
 * Registers [WebAuthnWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `navigator.credentials`, `PublicKeyCredential`,
 * `AuthenticatorAttestationResponse`, and `AuthenticatorAssertionResponse` backed by
 * [com.nexustools.knode.webauthn.WebAuthnManager].
 */
object WebAuthnWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(WebAuthnWebViewFeaturePlugin())
    }
}
