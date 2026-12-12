package com.nexustools.genericui.ext.speech2text

/**
 * Unified event payload delivered to [Speech2TextListener] for lifecycle, result, and error events.
 */
data class SpeechRecognitionEvent(
    val kind: SpeechRecognitionEventKind,
    val resultIndex: Int = 0,
    val results: List<SpeechRecognitionResultItem> = emptyList(),
    val errorCode: SpeechRecognitionErrorCode? = null,
    val errorMessage: String? = null,
    val interpretation: Any? = null
)
