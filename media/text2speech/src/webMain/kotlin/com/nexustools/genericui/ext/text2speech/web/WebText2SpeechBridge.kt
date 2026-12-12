package com.nexustools.genericui.ext.text2speech.web

internal data class WebSpeechVoiceInfo(
    val id: String,
    val name: String,
    val languageTag: String,
    val isDefault: Boolean,
    val isLocalService: Boolean
)

internal expect object WebText2SpeechBridge {
    fun isSupported(): Boolean

    fun listVoices(): List<WebSpeechVoiceInfo>

    fun speak(
        utteranceId: String,
        text: String,
        voiceId: String,
        languageTag: String,
        rate: Double,
        pitch: Double,
        volume: Double,
        flush: Boolean,
        onEvent: (eventType: String, utteranceId: String, charIndex: Int, charLength: Int, errorMsg: String) -> Unit
    )

    fun pause()

    fun resume()

    fun stop()
}
