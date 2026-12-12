package com.nexustools.genericui.ext.text2speech.spi

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener

/**
 * Service provider interface implemented by platform peers and companion extensions (such as
 * `:extensions:media:text2speech:remote`) to supply [Text2SpeechEngine] synthesis backends.
 */
interface Text2SpeechDriver : Disposable {
    val capabilities: Text2SpeechCapabilities
    val status: SpeechStatus

    fun setListener(listener: Text2SpeechListener?)

    fun speak(utteranceId: String, text: String, options: SpeechOptions)

    fun cancelUtterance(utteranceId: String)

    fun pause()

    fun resume()

    fun stop()

    fun listVoices(): List<SpeechVoice>

    fun defaultVoice(): SpeechVoice?

    fun defaultSettings(): SpeechDefaultSettings
}
