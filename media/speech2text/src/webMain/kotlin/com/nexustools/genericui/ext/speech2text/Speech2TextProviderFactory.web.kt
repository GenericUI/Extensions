package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.ext.speech2text.web.WebSpeech2TextProvider

/**
 * Web (`jsMain` & `wasmJsMain`) [Speech2TextProviderFactory] backed by browser `SpeechRecognition` /
 * `webkitSpeechRecognition`.
 */
actual object Speech2TextProviderFactory {
    actual fun createProvider(): Speech2TextProvider = WebSpeech2TextProvider()
}
