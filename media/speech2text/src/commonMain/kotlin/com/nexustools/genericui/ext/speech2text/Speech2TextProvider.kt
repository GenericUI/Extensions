package com.nexustools.genericui.ext.speech2text

/**
 * Platform or custom backend contract for speech-to-text recognition sessions.
 */
interface Speech2TextProvider {
    val isSupported: Boolean
    val backendId: String
    val unavailableReason: String?

    fun supportedLanguages(): List<String> = emptyList()

    fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    )

    fun stop(sessionId: String)

    fun abort(sessionId: String)

    fun dispose() {}
}
