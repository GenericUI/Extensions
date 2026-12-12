package com.nexustools.genericui.ext.speech2text

/**
 * Configuration options for a [SpeechRecognizer] session, aligned with W3C `SpeechRecognition`.
 */
data class SpeechRecognitionConfig(
    val lang: String = "",
    val continuous: Boolean = false,
    val interimResults: Boolean = false,
    val maxAlternatives: Int = 1,
    val grammars: List<SpeechGrammar> = emptyList()
) {
    init {
        if (maxAlternatives < 1) {
            throw Speech2TextException(
                message = "SpeechRecognitionConfig.maxAlternatives must be >= 1 (got $maxAlternatives).",
                errorCode = SpeechRecognitionErrorCode.ABORTED
            )
        }
    }
}
