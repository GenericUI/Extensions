package com.nexustools.genericui.ext.text2speech

/**
 * Queueing behavior applied when submitting a new speech utterance.
 */
enum class SpeechQueueMode {
    /** Appends the utterance behind any currently speaking or queued utterances. */
    QUEUE,

    /** Stops and purges any active or queued utterances before speaking immediately. */
    FLUSH
}
