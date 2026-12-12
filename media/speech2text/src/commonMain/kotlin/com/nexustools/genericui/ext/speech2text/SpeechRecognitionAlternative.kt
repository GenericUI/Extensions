package com.nexustools.genericui.ext.speech2text

/**
 * Single recognition hypothesis with its transcript and confidence score in `0f..1f`.
 */
data class SpeechRecognitionAlternative(
    val transcript: String,
    val confidence: Float = 1.0f
) {
    init {
        if (confidence.isNaN() || confidence.isInfinite() || confidence !in 0.0f..1.0f) {
            throw Speech2TextException(
                message = "SpeechRecognitionAlternative.confidence must be in 0f..1f (got $confidence).",
                errorCode = SpeechRecognitionErrorCode.ABORTED
            )
        }
    }
}
