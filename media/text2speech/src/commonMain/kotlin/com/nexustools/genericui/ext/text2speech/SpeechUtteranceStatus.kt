package com.nexustools.genericui.ext.text2speech

/**
 * Lifecycle state of an individual [SpeechUtteranceHandle].
 */
enum class SpeechUtteranceStatus {
    QUEUED,
    SPEAKING,
    PAUSED,
    COMPLETED,
    CANCELLED,
    ERROR;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == CANCELLED || this == ERROR
}
