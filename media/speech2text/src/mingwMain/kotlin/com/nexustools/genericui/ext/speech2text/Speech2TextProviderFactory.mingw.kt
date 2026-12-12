package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.ext.speech2text.windows.WindowsSpeech2TextProvider

/**
 * Windows native (`mingwX64`) [Speech2TextProviderFactory] backed by SAPI5
 * `System.Speech.Recognition.SpeechRecognitionEngine`.
 */
actual object Speech2TextProviderFactory {
    actual fun createProvider(): Speech2TextProvider = WindowsSpeech2TextProvider()
}
