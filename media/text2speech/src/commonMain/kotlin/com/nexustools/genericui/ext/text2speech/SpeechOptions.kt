package com.nexustools.genericui.ext.text2speech

/**
 * Options controlling voice, language, prosody, and queue behavior for a speech utterance.
 *
 * Any nullable parameter left as `null` instructs the backend to strictly obey the platform's
 * configured system default value for that setting.
 */
data class SpeechOptions(
    val voiceId: String? = null,
    val languageTag: String? = null,
    val rate: Float? = null,
    val pitch: Float? = null,
    val volume: Float? = null,
    val queueMode: SpeechQueueMode = SpeechQueueMode.QUEUE
) {
    init {
        if (rate != null && (!rate.isFinite() || rate <= 0f)) {
            throw Text2SpeechException(
                message = "Speech rate must be finite and greater than 0.0, got $rate.",
                errorCode = Text2SpeechErrorCode.INVALID_OPTIONS
            )
        }
        if (pitch != null && (!pitch.isFinite() || pitch <= 0f)) {
            throw Text2SpeechException(
                message = "Speech pitch must be finite and greater than 0.0, got $pitch.",
                errorCode = Text2SpeechErrorCode.INVALID_OPTIONS
            )
        }
        if (volume != null && (!volume.isFinite() || volume !in 0f..1f)) {
            throw Text2SpeechException(
                message = "Speech volume must be finite and in range 0.0..1.0, got $volume.",
                errorCode = Text2SpeechErrorCode.INVALID_OPTIONS
            )
        }
    }
}
