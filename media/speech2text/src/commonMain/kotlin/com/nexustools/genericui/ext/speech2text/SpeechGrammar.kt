package com.nexustools.genericui.ext.speech2text

/**
 * Speech recognition grammar entry aligned with W3C `SpeechGrammar`.
 */
data class SpeechGrammar(
    val src: String,
    val weight: Float = 1.0f
) {
    init {
        if (weight.isNaN() || weight.isInfinite() || weight < 0.0f) {
            throw Speech2TextException(
                message = "SpeechGrammar.weight must be a finite non-negative float (got $weight).",
                errorCode = SpeechRecognitionErrorCode.BAD_GRAMMAR
            )
        }
    }
}
