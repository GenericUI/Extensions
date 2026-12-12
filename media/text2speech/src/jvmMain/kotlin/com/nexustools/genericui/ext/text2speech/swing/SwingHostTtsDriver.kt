package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent

/**
 * Host OS text-to-speech driver abstraction used by [SwingText2SpeechImpl].
 */
internal interface SwingHostTtsDriver {
    val backendId: String
    val capabilities: Text2SpeechCapabilities

    fun probeSupport(): Boolean

    fun listVoices(): List<SpeechVoice>

    fun defaultVoice(): SpeechVoice?

    fun defaultSettings(): SpeechDefaultSettings

    fun speak(
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    )

    fun cancelUtterance(utteranceId: String)

    fun pause()

    fun resume()

    fun stop()

    fun dispose()
}
