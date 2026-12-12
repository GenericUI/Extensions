package com.nexustools.genericui.ext.text2speech

/**
 * Error codes reported by [Text2SpeechException] and [Text2SpeechEvent].
 */
enum class Text2SpeechErrorCode {
    UNSUPPORTED,
    NOT_INITIALIZED,
    INVALID_OPTIONS,
    VOICE_NOT_FOUND,
    ENGINE_FAILURE,
    CANCELLED,
    DISPOSED
}
