package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig

internal interface JvmHostSpeech2TextDriver {
    val backendId: String
    val isSupported: Boolean
    val unavailableReason: String?

    fun supportedLanguages(): List<String>

    fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    )

    fun stop(sessionId: String)

    fun abort(sessionId: String)

    fun dispose()
}
