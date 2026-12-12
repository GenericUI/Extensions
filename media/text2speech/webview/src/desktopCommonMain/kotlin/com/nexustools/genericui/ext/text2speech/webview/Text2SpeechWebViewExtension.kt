package com.nexustools.genericui.ext.text2speech.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:media:text2speech:webview`.
 *
 * Registers [Text2SpeechWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `window.speechSynthesis`, `SpeechSynthesisUtterance`,
 * `SpeechSynthesisVoice`, and `SpeechSynthesisEvent` backed by [com.nexustools.genericui.ext.text2speech.Text2Speech].
 */
object Text2SpeechWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(Text2SpeechWebViewFeaturePlugin())
    }
}
