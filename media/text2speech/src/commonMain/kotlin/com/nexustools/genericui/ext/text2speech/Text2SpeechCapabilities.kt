package com.nexustools.genericui.ext.text2speech

/**
 * Capabilities and runtime support flags reported by a platform's [Text2SpeechEngine].
 */
data class Text2SpeechCapabilities(
    val isSupported: Boolean = false,
    val backendId: String = "unsupported",
    val supportsVoiceSelection: Boolean = false,
    val supportsLanguageSelection: Boolean = false,
    val supportsRate: Boolean = false,
    val supportsPitch: Boolean = false,
    val supportsVolume: Boolean = false,
    val supportsPauseResume: Boolean = false,
    val supportsQueueFlush: Boolean = true,
    val obeysSystemDefaults: Boolean = true,
    val unavailableReason: String? = null
)
