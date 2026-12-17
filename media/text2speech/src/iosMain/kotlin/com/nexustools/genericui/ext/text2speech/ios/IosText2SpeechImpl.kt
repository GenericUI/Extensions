@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.ios

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechNativeImpl
import com.nexustools.genericui.ext.text2speech.apple.AppleAvSpeechBridge
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDuckOthers
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive

private val catchLogger = NullLogger("genericui:text2speech")

/**
 * iOS & iPadOS implementation of [Text2SpeechNativeImpl] backed by `AVSpeechSynthesizer` and
 * `AVAudioSession` playback category configuration.
 */
internal class IosText2SpeechImpl : Text2SpeechNativeImpl {
    private val bridge = AppleAvSpeechBridge(
        backendId = "ios-avspeech",
        onBeforeSpeak = { configureAudioSession(active = true) },
        onAfterStopOrDispose = { configureAudioSession(active = false) }
    )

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

    private fun configureAudioSession(active: Boolean) {
        try {
            val session = AVAudioSession.sharedInstance()
            if (active) {
                session.setCategory(
                    category = AVAudioSessionCategoryPlayback,
                    withOptions = AVAudioSessionCategoryOptionDuckOthers or AVAudioSessionCategoryOptionMixWithOthers,
                    error = null
                )
                session.setActive(true, error = null)
            } else {
                session.setActive(false, error = null)
            }
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
    }
}
