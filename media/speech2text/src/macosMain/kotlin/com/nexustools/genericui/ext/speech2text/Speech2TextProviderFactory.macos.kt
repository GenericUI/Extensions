package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.ext.speech2text.macos.MacosSpeech2TextProvider

/**
 * macOS (`macosArm64`) [Speech2TextProviderFactory] backed by Apple `SFSpeechRecognizer` /
 * `NSSpeechRecognizer`.
 */
actual object Speech2TextProviderFactory {
    actual fun createProvider(): Speech2TextProvider = MacosSpeech2TextProvider()
}
