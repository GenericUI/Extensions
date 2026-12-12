package com.nexustools.genericui.ext.text2speech

/**
 * Describes an installed or available speech synthesis voice on the host platform.
 */
data class SpeechVoice(
    val id: String,
    val name: String,
    val languageTag: String,
    val gender: SpeechVoiceGender = SpeechVoiceGender.UNSPECIFIED,
    val quality: SpeechVoiceQuality = SpeechVoiceQuality.DEFAULT,
    val isDefault: Boolean = false,
    val isNetworkRequired: Boolean = false
)
