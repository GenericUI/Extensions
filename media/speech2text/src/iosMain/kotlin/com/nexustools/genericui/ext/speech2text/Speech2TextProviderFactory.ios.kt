package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.ext.speech2text.ios.IosSpeech2TextProvider

/**
 * iOS & iPadOS [Speech2TextProviderFactory] backed by Apple `SFSpeechRecognizer` and `AVAudioSession`.
 */
actual object Speech2TextProviderFactory {
    actual fun createProvider(): Speech2TextProvider = IosSpeech2TextProvider()
}
