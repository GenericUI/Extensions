@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.apple

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.SpeechVoiceQuality
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.useContents
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesisVoiceGender
import platform.AVFAudio.AVSpeechSynthesisVoiceQualityEnhanced
import platform.AVFAudio.AVSpeechSynthesisVoiceQualityPremium
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.AVSpeechUtteranceMaximumSpeechRate
import platform.AVFAudio.AVSpeechUtteranceMinimumSpeechRate
import platform.Foundation.NSRange
import platform.Foundation.NSThread
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private val catchLogger = NullLogger("genericui:text2speech")

/**
 * Shared Apple (`macosMain` & `iosMain`) bridge wrapping `AVSpeechSynthesizer`,
 * `AVSpeechUtterance`, `AVSpeechSynthesisVoice`, and `AVSpeechSynthesizerDelegateProtocol`.
 */
internal class AppleAvSpeechBridge(
    private val backendId: String,
    private val onBeforeSpeak: () -> Unit = {},
    private val onAfterStopOrDispose: () -> Unit = {}
) {
    private val lock = KNodePlatformLock()
    private val state = Text2SpeechStateSupport()
    private val activeUtterances = linkedMapOf<AVSpeechUtterance, Pair<String, String>>()
    private var synthesizer: AVSpeechSynthesizer? = null

    // Strong reference is required because AVSpeechSynthesizer.delegate is weak in ObjC.
    private val delegate = SynthesizerDelegate()

    private val available: Boolean = try {
        AVSpeechSynthesisVoice.speechVoices().isNotEmpty()
    } catch (caughtEx1: Throwable) {
        if (caughtEx1 is CancellationException) throw caughtEx1
        if (caughtEx1 is Error) throw caughtEx1
        catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        false
    }

    val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = available,
            backendId = backendId,
            supportsVoiceSelection = available,
            supportsLanguageSelection = available,
            supportsRate = available,
            supportsPitch = available,
            supportsVolume = available,
            supportsPauseResume = available,
            supportsQueueFlush = available,
            obeysSystemDefaults = true,
            unavailableReason = if (available) {
                null
            } else {
                "No AVSpeechSynthesisVoice instances are available on this Apple host."
            }
        )

    val status: SpeechStatus
        get() = if (!available) SpeechStatus.UNSUPPORTED else state.status

    val isDisposed: Boolean
        get() = state.isDisposed

    init {
        if (!available) {
            state.setStatus(SpeechStatus.UNSUPPORTED)
        }
    }

    fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        ensureOperational()
        val selectedVoice = resolveVoice(options)
        if (!options.voiceId.isNullOrBlank() && selectedVoice == null) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.VOICE_NOT_FOUND,
                    errorMessage = "Requested AVSpeechSynthesisVoice '${options.voiceId}' was not found."
                )
            )
            return
        }

        runOnAppleMain {
            if (state.isDisposed) return@runOnAppleMain
            onBeforeSpeak()
            val synth = ensureSynthesizer()
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            }
            val utterance = AVSpeechUtterance.speechUtteranceWithString(text)
            if (selectedVoice != null) {
                utterance.voice = selectedVoice
            }
            options.rate?.let { rate ->
                utterance.rate = mapNormalizedRate(rate)
            }
            options.pitch?.let { pitch ->
                utterance.pitchMultiplier = pitch.coerceIn(0.5f, 2.0f)
            }
            options.volume?.let { volume ->
                utterance.volume = volume.coerceIn(0f, 1f)
            }
            lock.withLock {
                activeUtterances[utterance] = utteranceId to text
            }
            synth.speakUtterance(utterance)
        }
    }

    fun cancelUtterance(utteranceId: String) {
        ensureOperational()
        val hasTarget = lock.withLock {
            activeUtterances.values.any { it.first == utteranceId }
        }
        if (hasTarget) {
            stop()
        }
    }

    fun pause() {
        ensureOperational()
        runOnAppleMain {
            if (!state.isDisposed) {
                synthesizer?.pauseSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            }
        }
    }

    fun resume() {
        ensureOperational()
        runOnAppleMain {
            if (!state.isDisposed) {
                synthesizer?.continueSpeaking()
            }
        }
    }

    fun stop() {
        ensureOperational()
        runOnAppleMain {
            if (!state.isDisposed) {
                synthesizer?.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
                onAfterStopOrDispose()
            }
        }
    }

    fun listVoices(): List<SpeechVoice> {
        ensureOperational()
        val defaultLang = try {
            AVSpeechSynthesisVoice.currentLanguageCode()
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            null
        }
        val defaultVoiceId = defaultLang?.let {
            try {
                AVSpeechSynthesisVoice.voiceWithLanguage(it)?.identifier
            } catch (caughtEx3: Throwable) {
                if (caughtEx3 is CancellationException) throw caughtEx3
                if (caughtEx3 is Error) throw caughtEx3
                catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
                null
            }
        }
        return AVSpeechSynthesisVoice.speechVoices()
            .filterIsInstance<AVSpeechSynthesisVoice>()
            .map { avVoice ->
                val gender = when (avVoice.gender) {
                    AVSpeechSynthesisVoiceGender.AVSpeechSynthesisVoiceGenderMale -> SpeechVoiceGender.MALE
                    AVSpeechSynthesisVoiceGender.AVSpeechSynthesisVoiceGenderFemale -> SpeechVoiceGender.FEMALE
                    else -> SpeechVoiceGender.UNSPECIFIED
                }
                val quality = when (avVoice.quality) {
                    AVSpeechSynthesisVoiceQualityPremium -> SpeechVoiceQuality.PREMIUM
                    AVSpeechSynthesisVoiceQualityEnhanced -> SpeechVoiceQuality.ENHANCED
                    else -> SpeechVoiceQuality.DEFAULT
                }
                SpeechVoice(
                    id = avVoice.identifier,
                    name = avVoice.name,
                    languageTag = avVoice.language,
                    gender = gender,
                    quality = quality,
                    isDefault = defaultVoiceId != null && avVoice.identifier == defaultVoiceId,
                    isNetworkRequired = false
                )
            }
    }

    fun defaultVoice(): SpeechVoice? {
        ensureOperational()
        val voices = listVoices()
        return voices.firstOrNull { it.isDefault } ?: voices.firstOrNull()
    }

    fun defaultSettings(): SpeechDefaultSettings {
        ensureOperational()
        val defVoice = defaultVoice()
        return SpeechDefaultSettings(
            defaultVoiceId = defVoice?.id,
            defaultLanguageTag = defVoice?.languageTag ?: try {
                AVSpeechSynthesisVoice.currentLanguageCode()
            } catch (caughtEx4: Throwable) {
                if (caughtEx4 is CancellationException) throw caughtEx4
                if (caughtEx4 is Error) throw caughtEx4
                catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
                null
            },
            rate = 1.0f,
            pitch = 1.0f,
            volume = 1.0f
        )
    }

    fun dispose() {
        if (state.isDisposed) return
        val synth = lock.withLock {
            val s = synthesizer
            synthesizer = null
            activeUtterances.clear()
            s
        }
        state.markDisposed()
        if (synth != null) {
            runOnAppleMain {
                try {
                    synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
                    synth.delegate = null
                } catch (caughtEx5: Throwable) {
                    if (caughtEx5 is CancellationException) throw caughtEx5
                    if (caughtEx5 is Error) throw caughtEx5
                    catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
                }
                onAfterStopOrDispose()
            }
        }
    }

    private fun ensureOperational() {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (state.isDisposed) {
            throw Text2SpeechException(
                message = "AppleAvSpeechBridge has been disposed.",
                errorCode = Text2SpeechErrorCode.DISPOSED
            )
        }
    }

    private fun ensureSynthesizer(): AVSpeechSynthesizer {
        val existing = lock.withLock { synthesizer }
        if (existing != null) return existing
        val created = AVSpeechSynthesizer()
        created.delegate = delegate
        lock.withLock {
            synthesizer = created
        }
        return created
    }

    private fun resolveVoice(options: SpeechOptions): AVSpeechSynthesisVoice? {
        val voiceId = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }
        if (voiceId != null) {
            AVSpeechSynthesisVoice.voiceWithIdentifier(voiceId)?.let { return it }
            val byName = AVSpeechSynthesisVoice.speechVoices()
                .filterIsInstance<AVSpeechSynthesisVoice>()
                .firstOrNull {
                    it.identifier.equals(voiceId, ignoreCase = true) ||
                        it.name.equals(voiceId, ignoreCase = true)
                }
            return byName
        }
        val lang = options.languageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        AVSpeechSynthesisVoice.voiceWithLanguage(lang)?.let { return it }
        val voices = listVoices()
        val matched = Text2SpeechStateSupport.matchVoice(voices, null, lang) ?: return null
        return AVSpeechSynthesisVoice.voiceWithIdentifier(matched.id)
    }

    private fun mapNormalizedRate(rate: Float): Float {
        val minRate = AVSpeechUtteranceMinimumSpeechRate
        val defRate = AVSpeechUtteranceDefaultSpeechRate
        val maxRate = AVSpeechUtteranceMaximumSpeechRate
        val raw = if (rate < 1.0f) {
            minRate + (defRate - minRate) * rate.coerceIn(0f, 1f)
        } else {
            defRate + (maxRate - defRate) * ((rate - 1.0f) / 2.0f).coerceIn(0f, 1f)
        }
        return raw.coerceIn(minRate, maxRate)
    }

    private fun runOnAppleMain(block: () -> Unit) {
        if (NSThread.isMainThread) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue(), block)
        }
    }

    private fun dispatchEvent(event: Text2SpeechEvent) {
        GenericUiThreading.runOnLogic {
            state.emitNativeEvent(event)
        }
    }

    private fun lookupUtterance(utterance: AVSpeechUtterance, remove: Boolean): Pair<String, String>? =
        lock.withLock {
            if (remove) {
                activeUtterances.remove(utterance)
            } else {
                activeUtterances[utterance]
            }
        }

    private inner class SynthesizerDelegate : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didStartSpeechUtterance: AVSpeechUtterance
        ) {
            val info = lookupUtterance(didStartSpeechUtterance, remove = false) ?: return
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.STARTED,
                    utteranceId = info.first,
                    text = info.second,
                    status = SpeechStatus.SPEAKING
                )
            )
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didPauseSpeechUtterance: AVSpeechUtterance
        ) {
            val info = lookupUtterance(didPauseSpeechUtterance, remove = false) ?: return
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.PAUSED,
                    utteranceId = info.first,
                    text = info.second,
                    status = SpeechStatus.PAUSED
                )
            )
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didContinueSpeechUtterance: AVSpeechUtterance
        ) {
            val info = lookupUtterance(didContinueSpeechUtterance, remove = false) ?: return
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.RESUMED,
                    utteranceId = info.first,
                    text = info.second,
                    status = SpeechStatus.SPEAKING
                )
            )
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didFinishSpeechUtterance: AVSpeechUtterance
        ) {
            val info = lookupUtterance(didFinishSpeechUtterance, remove = true) ?: return
            val nextStatus = lock.withLock {
                if (activeUtterances.isEmpty()) SpeechStatus.IDLE else SpeechStatus.SPEAKING
            }
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.COMPLETED,
                    utteranceId = info.first,
                    text = info.second,
                    status = nextStatus
                )
            )
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didCancelSpeechUtterance: AVSpeechUtterance
        ) {
            val info = lookupUtterance(didCancelSpeechUtterance, remove = true) ?: return
            val nextStatus = lock.withLock {
                if (activeUtterances.isEmpty()) SpeechStatus.IDLE else SpeechStatus.SPEAKING
            }
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = info.first,
                    text = info.second,
                    status = nextStatus
                )
            )
        }

        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            willSpeakRangeOfSpeechString: CValue<NSRange>,
            utterance: AVSpeechUtterance
        ) {
            val info = lookupUtterance(utterance, remove = false) ?: return
            val (loc, len) = willSpeakRangeOfSpeechString.useContents {
                location.toInt() to length.toInt()
            }
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.BOUNDARY,
                    utteranceId = info.first,
                    text = info.second,
                    charIndex = loc,
                    charLength = len,
                    status = SpeechStatus.SPEAKING
                )
            )
        }
    }
}
