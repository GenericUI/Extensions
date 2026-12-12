package com.nexustools.genericui.ext.text2speech

/**
 * Event emitted by a [Text2SpeechEngine] to registered [Text2SpeechListener] instances.
 */
data class Text2SpeechEvent(
    val type: Text2SpeechEventType,
    val utteranceId: String? = null,
    val text: String? = null,
    val charIndex: Int? = null,
    val charLength: Int? = null,
    val status: SpeechStatus = SpeechStatus.IDLE,
    val errorCode: Text2SpeechErrorCode? = null,
    val errorMessage: String? = null
)
