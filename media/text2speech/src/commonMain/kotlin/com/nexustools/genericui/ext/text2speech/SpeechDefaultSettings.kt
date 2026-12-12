package com.nexustools.genericui.ext.text2speech

/**
 * Snapshot of the platform speech engine's system-configured default settings.
 */
data class SpeechDefaultSettings(
    val defaultVoiceId: String? = null,
    val defaultLanguageTag: String? = null,
    val rate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val volume: Float = 1.0f
)
