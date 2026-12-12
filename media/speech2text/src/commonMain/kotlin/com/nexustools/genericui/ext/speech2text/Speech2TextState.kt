package com.nexustools.genericui.ext.speech2text

/**
 * Lifecycle state of a [SpeechRecognizer] session.
 */
enum class Speech2TextState {
    IDLE,
    STARTING,
    LISTENING,
    STOPPING
}
