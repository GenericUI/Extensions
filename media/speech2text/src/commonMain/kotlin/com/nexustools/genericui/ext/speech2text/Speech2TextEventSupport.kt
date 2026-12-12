package com.nexustools.genericui.ext.speech2text

internal object Speech2TextEventSupport {
    fun emitErrorAndEnd(
        listener: Speech2TextListener,
        errorCode: SpeechRecognitionErrorCode,
        errorMessage: String
    ) {
        listener.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(
                kind = SpeechRecognitionEventKind.ERROR,
                errorCode = errorCode,
                errorMessage = errorMessage
            )
        )
        listener.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.END)
        )
    }

    fun normalizeLanguageTag(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return trimmed.replace('_', '-')
    }
}
