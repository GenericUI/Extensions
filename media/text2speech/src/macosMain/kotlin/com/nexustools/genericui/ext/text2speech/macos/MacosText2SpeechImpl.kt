package com.nexustools.genericui.ext.text2speech.macos

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechNativeImpl
import com.nexustools.genericui.ext.text2speech.apple.AppleAvSpeechBridge

/**
 * macOS implementation of [Text2SpeechNativeImpl] backed by `AVSpeechSynthesizer`.
 */
internal class MacosText2SpeechImpl : Text2SpeechNativeImpl {
    private val bridge = AppleAvSpeechBridge(backendId = "macos-avspeech")

    override val capabilities: Text2SpeechCapabilities
        get() = bridge.capabilities

    override val status: SpeechStatus
        get() = bridge.status

    override val isDisposed: Boolean
        get() = bridge.isDisposed

    override fun setListener(listener: Text2SpeechListener?) = bridge.setListener(listener)

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) =
        bridge.speak(utteranceId, text, options)

    override fun cancelUtterance(utteranceId: String) = bridge.cancelUtterance(utteranceId)

    override fun pause() = bridge.pause()

    override fun resume() = bridge.resume()

    override fun stop() = bridge.stop()

    override fun listVoices(): List<SpeechVoice> = bridge.listVoices()

    override fun defaultVoice(): SpeechVoice? = bridge.defaultVoice()

    override fun defaultSettings(): SpeechDefaultSettings = bridge.defaultSettings()

    override fun dispose() = bridge.dispose()
}
