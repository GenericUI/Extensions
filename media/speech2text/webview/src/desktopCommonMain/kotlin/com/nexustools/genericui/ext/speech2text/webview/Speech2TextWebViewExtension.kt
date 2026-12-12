package com.nexustools.genericui.ext.speech2text.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:media:speech2text:webview`.
 *
 * Registers [Speech2TextWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `SpeechRecognition`, `webkitSpeechRecognition`,
 * `SpeechGrammar`, `SpeechGrammarList`, `SpeechRecognitionEvent`, and
 * `SpeechRecognitionErrorEvent` backed by [com.nexustools.genericui.ext.speech2text.Speech2TextExtension].
 */
object Speech2TextWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(Speech2TextWebViewFeaturePlugin())
    }
}
