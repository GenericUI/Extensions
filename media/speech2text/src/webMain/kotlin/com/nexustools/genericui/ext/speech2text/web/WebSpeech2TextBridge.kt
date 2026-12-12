package com.nexustools.genericui.ext.speech2text.web

internal expect object WebSpeech2TextBridge {
    fun isSupported(): Boolean

    fun start(
        sessionId: String,
        lang: String,
        continuous: Boolean,
        interimResults: Boolean,
        maxAlternatives: Int,
        encodedGrammars: String,
        onEvent: (
            eventType: String,
            resultIndex: Int,
            encodedResults: String,
            errorName: String,
            errorMessage: String
        ) -> Unit
    )

    fun stop(sessionId: String)

    fun abort(sessionId: String)
}
