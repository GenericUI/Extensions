package com.nexustools.genericui.ext.speech2text

/**
 * A single recognition result item (interim or final) holding ranked [SpeechRecognitionAlternative]s.
 */
data class SpeechRecognitionResultItem(
    val isFinal: Boolean,
    val alternatives: List<SpeechRecognitionAlternative>
) {
    val bestTranscript: String
        get() = alternatives.firstOrNull()?.transcript.orEmpty()
}
