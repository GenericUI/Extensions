@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.linux

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechNativeImpl
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.threading.GenericUiThreading
import kotlin.math.roundToInt

/**
 * Linux implementation of [Text2SpeechNativeImpl] backed by `espeak-ng` / `espeak` CLI
 * (preferred for isolated per-engine queueing and `SIGSTOP`/`SIGCONT` pause/resume) or
 * dynamically `dlopen`'d `libespeak-ng` / `libespeak`.
 */
internal class LinuxText2SpeechImpl(
    binaryCandidates: List<String> = listOf("espeak-ng", "espeak"),
    allowSharedLibraryFallback: Boolean = true
) : Text2SpeechNativeImpl {

    private val state = Text2SpeechStateSupport()
    private val cliDriver = LinuxEspeakCliDriver(binaryCandidates) { event ->
        state.emitNativeEvent(event)
    }
    private val hasCli: Boolean = cliDriver.isAvailable
    private val hasNativeLib: Boolean = !hasCli && allowSharedLibraryFallback && LinuxEspeakNativeBindings.ensureInitialized()
    private val available: Boolean = hasCli || hasNativeLib

    private var initialNativeRate: Int? = if (hasNativeLib) {
        LinuxEspeakNativeBindings.getDefaultParameter(LinuxEspeakNativeBindings.ESPEAK_RATE)
    } else {
        null
    }
    private var initialNativePitch: Int? = if (hasNativeLib) {
        LinuxEspeakNativeBindings.getDefaultParameter(LinuxEspeakNativeBindings.ESPEAK_PITCH)
    } else {
        null
    }
    private var initialNativeVolume: Int? = if (hasNativeLib) {
        LinuxEspeakNativeBindings.getDefaultParameter(LinuxEspeakNativeBindings.ESPEAK_VOLUME)
    } else {
        null
    }

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = available,
            backendId = "linux-espeak",
            supportsVoiceSelection = available,
            supportsLanguageSelection = available,
            supportsRate = available,
            supportsPitch = available,
            supportsVolume = available,
            supportsPauseResume = hasCli,
            supportsQueueFlush = available,
            obeysSystemDefaults = true,
            unavailableReason = if (available) {
                null
            } else {
                "Neither espeak-ng/espeak CLI nor libespeak-ng/libespeak shared library is installed."
            }
        )

    override val status: SpeechStatus
        get() = if (!available) SpeechStatus.UNSUPPORTED else state.status

    override val isDisposed: Boolean
        get() = state.isDisposed

    init {
        if (!available) {
            state.setStatus(SpeechStatus.UNSUPPORTED)
        }
    }

    override fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        ensureOperational()
        if (hasCli) {
            cliDriver.enqueueSpeak(utteranceId, text, options)
            return
        }
        speakWithNativeLibrary(utteranceId, text, options)
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureOperational()
        if (hasCli) {
            cliDriver.cancelUtterance(utteranceId)
        } else {
            LinuxEspeakNativeBindings.cancel()
            GenericUiThreading.runOnLogic {
                state.emitNativeEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = utteranceId,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
    }

    override fun pause() {
        ensureOperational()
        if (!hasCli) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.pause",
                backendName = "linux-espeak",
                message = "Pause/resume requires the espeak-ng/espeak CLI subprocess driver."
            )
        }
        cliDriver.pause()
    }

    override fun resume() {
        ensureOperational()
        if (!hasCli) {
            throw Text2SpeechUnsupportedException(
                capability = "text2speech.resume",
                backendName = "linux-espeak",
                message = "Pause/resume requires the espeak-ng/espeak CLI subprocess driver."
            )
        }
        cliDriver.resume()
    }

    override fun stop() {
        ensureOperational()
        if (hasCli) {
            cliDriver.stop()
        } else {
            LinuxEspeakNativeBindings.cancel()
        }
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureOperational()
        return if (hasCli) cliDriver.listVoices() else LinuxEspeakNativeBindings.listVoices()
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureOperational()
        val voices = listVoices()
        return voices.firstOrNull { it.isDefault } ?: voices.firstOrNull()
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        ensureOperational()
        val defVoice = defaultVoice()
        return SpeechDefaultSettings(
            defaultVoiceId = defVoice?.id,
            defaultLanguageTag = defVoice?.languageTag,
            rate = 1.0f,
            pitch = 1.0f,
            volume = 1.0f
        )
    }

    override fun dispose() {
        if (state.isDisposed) return
        cliDriver.dispose()
        if (hasNativeLib) {
            LinuxEspeakNativeBindings.cancel()
        }
        state.markDisposed()
    }

    private fun speakWithNativeLibrary(utteranceId: String, text: String, options: SpeechOptions) {
        if (options.queueMode == SpeechQueueMode.FLUSH) {
            LinuxEspeakNativeBindings.cancel()
        }
        val voiceTarget = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }
            ?: options.languageTag?.trim()?.takeIf { it.isNotEmpty() }
            ?: defaultVoice()?.id
        if (voiceTarget != null) {
            LinuxEspeakNativeBindings.setVoiceByName(voiceTarget)
        }
        val targetRate = options.rate?.let { (175f * it).roundToInt().coerceIn(80, 450) } ?: (initialNativeRate ?: 175)
        val targetPitch = options.pitch?.let { (50f * it).roundToInt().coerceIn(0, 99) } ?: (initialNativePitch ?: 50)
        val targetVolume = options.volume?.let { (100f * it).roundToInt().coerceIn(0, 200) } ?: (initialNativeVolume ?: 100)
        LinuxEspeakNativeBindings.setParameter(LinuxEspeakNativeBindings.ESPEAK_RATE, targetRate)
        LinuxEspeakNativeBindings.setParameter(LinuxEspeakNativeBindings.ESPEAK_PITCH, targetPitch)
        LinuxEspeakNativeBindings.setParameter(LinuxEspeakNativeBindings.ESPEAK_VOLUME, targetVolume)

        GenericUiThreading.runOnLogic {
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.STARTED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.SPEAKING
                )
            )
        }
        val ok = LinuxEspeakNativeBindings.synthUtf8(text) && LinuxEspeakNativeBindings.synchronize()
        GenericUiThreading.runOnLogic {
            if (ok) {
                state.emitNativeEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.COMPLETED,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.IDLE
                    )
                )
            } else {
                state.emitNativeEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "libespeak synth failed."
                    )
                )
            }
        }
    }

    private fun ensureOperational() {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (state.isDisposed) {
            throw Text2SpeechException(
                message = "LinuxText2SpeechImpl has been disposed.",
                errorCode = Text2SpeechErrorCode.DISPOSED
            )
        }
    }
}
