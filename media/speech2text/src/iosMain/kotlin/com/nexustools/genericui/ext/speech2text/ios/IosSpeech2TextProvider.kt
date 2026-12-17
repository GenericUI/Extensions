@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.speech2text.ios

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.apple.AppleSpeechRecognitionBridge
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.setActive

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * iOS & iPadOS [Speech2TextProvider] backed by `SFSpeechRecognizer` and `AVAudioSession`.
 */
internal class IosSpeech2TextProvider : Speech2TextProvider {

    private val bridge = AppleSpeechRecognitionBridge(
        backendId = "ios-speech",
        onBeforeStartAudio = { configureAudioSession(active = true) },
        onAfterEndAudio = { configureAudioSession(active = false) }
    )

    override val backendId: String = "ios-speech"

    override val isSupported: Boolean
        get() = bridge.isSupported

    override val unavailableReason: String?
        get() = bridge.unavailableReason

    override fun supportedLanguages(): List<String> = bridge.supportedLanguages()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) = bridge.start(sessionId, config, listener)

    override fun stop(sessionId: String) = bridge.stop(sessionId)

    override fun abort(sessionId: String) = bridge.abort(sessionId)

    override fun dispose() = bridge.dispose()

    private fun configureAudioSession(active: Boolean) {
        try {
            val session = AVAudioSession.sharedInstance()
            if (active) {
                session.setCategory(
                    category = AVAudioSessionCategoryRecord,
                    mode = AVAudioSessionModeMeasurement,
                    options = 0uL,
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
