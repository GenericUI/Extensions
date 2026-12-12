package com.nexustools.genericui.ext.text2speech

/**
 * Explicit provider for unsupported backends (such as Terminal Curses or headless environments).
 */
object UnsupportedText2SpeechProvider {
    fun register(
        backendId: String = "unsupported",
        reason: String = "Text-to-speech is not supported on backend '$backendId'."
    ) {
        Text2SpeechRegistry.factory = {
            UnsupportedText2SpeechNativeImpl(backendId = backendId, reason = reason)
        }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(
        backendId: String = "unsupported",
        reason: String = "Text-to-speech is not supported on backend '$backendId'."
    ): Text2SpeechEngine {
        register(backendId = backendId, reason = reason)
        return Text2SpeechEngine(
            nativeImpl = UnsupportedText2SpeechNativeImpl(backendId = backendId, reason = reason)
        )
    }
}
