package com.nexustools.genericui.ext.text2speech

/**
 * Operational lifecycle status of a [Text2SpeechEngine].
 */
enum class SpeechStatus {
    /** Engine is ready and not currently speaking. */
    IDLE,

    /** Engine is actively synthesizing or outputting speech. */
    SPEAKING,

    /** Active speech output is paused and can be resumed. */
    PAUSED,

    /** No text-to-speech runtime support is available on the active backend or host. */
    UNSUPPORTED,

    /** Engine encountered an operational synthesis or initialization error. */
    ERROR
}
