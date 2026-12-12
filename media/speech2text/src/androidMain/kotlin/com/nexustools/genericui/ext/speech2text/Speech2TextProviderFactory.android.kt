package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.ext.speech2text.android.AndroidSpeech2TextProvider

/**
 * Android [Speech2TextProviderFactory] backed by `android.speech.SpeechRecognizer`.
 */
actual object Speech2TextProviderFactory {
    actual fun createProvider(): Speech2TextProvider = AndroidSpeech2TextProvider()
}
