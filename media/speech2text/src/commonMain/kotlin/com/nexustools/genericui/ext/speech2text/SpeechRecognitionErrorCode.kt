package com.nexustools.genericui.ext.speech2text

/**
 * Standardized speech recognition error codes aligned with W3C `SpeechRecognitionErrorCode`.
 */
enum class SpeechRecognitionErrorCode(
    val w3cName: String
) {
    NO_SPEECH("no-speech"),
    ABORTED("aborted"),
    AUDIO_CAPTURE("audio-capture"),
    NETWORK("network"),
    NOT_ALLOWED("not-allowed"),
    SERVICE_NOT_ALLOWED("service-not-allowed"),
    BAD_GRAMMAR("bad-grammar"),
    LANGUAGE_NOT_SUPPORTED("language-not-supported");

    companion object {
        fun fromW3cName(name: String?): SpeechRecognitionErrorCode? {
            val normalized = name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.firstOrNull { it.w3cName == normalized }
        }
    }
}
