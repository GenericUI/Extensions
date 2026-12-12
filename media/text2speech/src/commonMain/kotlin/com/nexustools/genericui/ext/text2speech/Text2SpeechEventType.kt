package com.nexustools.genericui.ext.text2speech

/**
 * Types of lifecycle and synthesis events emitted by a [Text2SpeechEngine].
 */
enum class Text2SpeechEventType {
    STARTED,
    PAUSED,
    RESUMED,
    COMPLETED,
    CANCELLED,
    ERROR,
    BOUNDARY,
    STATUS_CHANGED
}
