package com.nexustools.genericui.ext.text2speech.web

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
import com.nexustools.genericui.ext.text2speech.Text2SpeechNativeImpl
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport

private val catchLogger = NullLogger("genericui:text2speech")

/**
 * Web (`js` and `wasmJs`) implementation of [Text2SpeechNativeImpl] backed by the W3C Web Speech
 * API (`window.speechSynthesis` and `SpeechSynthesisUtterance`).
 */
internal class WebText2SpeechImpl : Text2SpeechNativeImpl {

    private val state = Text2SpeechStateSupport()
    private val activeTexts = linkedMapOf<String, String>()
    private val supported: Boolean = try {
        WebText2SpeechBridge.isSupported()
    } catch (caughtEx1: Throwable) {
        if (caughtEx1 is CancellationException) throw caughtEx1
        if (caughtEx1 is Error) throw caughtEx1
        catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        false
    }

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = supported,
            backendId = "web-speechsynthesis",
            supportsVoiceSelection = supported,
            supportsLanguageSelection = supported,
            supportsRate = supported,
            supportsPitch = supported,
            supportsVolume = supported,
            supportsPauseResume = supported,
            supportsQueueFlush = supported,
            obeysSystemDefaults = true,
            unavailableReason = if (supported) {
                null
            } else {
                "Browser window.speechSynthesis / SpeechSynthesisUtterance API is unavailable."
            }
        )

    override val status: SpeechStatus
        get() = if (!supported) SpeechStatus.UNSUPPORTED else state.status

    override val isDisposed: Boolean
        get() = state.isDisposed

    init {
        if (!supported) {
            state.setStatus(SpeechStatus.UNSUPPORTED)
        }
    }

    override fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        ensureOperational()
        val flush = options.queueMode == SpeechQueueMode.FLUSH
        if (flush) {
            val flushed = activeTexts.entries.map { it.key to it.value }
            activeTexts.clear()
            for ((fid, ftext) in flushed) {
                state.emitNativeEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = fid,
                        text = ftext,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
        activeTexts[utteranceId] = text
        WebText2SpeechBridge.speak(
            utteranceId = utteranceId,
            text = text,
            voiceId = options.voiceId?.trim().orEmpty(),
            languageTag = options.languageTag?.trim().orEmpty(),
            rate = options.rate?.toDouble() ?: -1.0,
            pitch = options.pitch?.toDouble() ?: -1.0,
            volume = options.volume?.toDouble() ?: -1.0,
            flush = flush
        ) { eventType, uid, charIndex, charLength, errMsg ->
            handleBridgeEvent(eventType, uid, charIndex, charLength, errMsg)
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureOperational()
        val removedText = activeTexts.remove(utteranceId)
        if (removedText != null) {
            WebText2SpeechBridge.stop()
            val others = activeTexts.entries.map { it.key to it.value }
            activeTexts.clear()
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    text = removedText,
                    status = SpeechStatus.IDLE
                )
            )
            for ((oid, otext) in others) {
                state.emitNativeEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = oid,
                        text = otext,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
    }

    override fun pause() {
        ensureOperational()
        WebText2SpeechBridge.pause()
    }

    override fun resume() {
        ensureOperational()
        WebText2SpeechBridge.resume()
    }

    override fun stop() {
        ensureOperational()
        val remaining = activeTexts.entries.map { it.key to it.value }
        activeTexts.clear()
        WebText2SpeechBridge.stop()
        for ((id, txt) in remaining) {
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = id,
                    text = txt,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureOperational()
        return WebText2SpeechBridge.listVoices().map { v ->
            SpeechVoice(
                id = v.id,
                name = v.name,
                languageTag = v.languageTag,
                gender = SpeechVoiceGender.UNSPECIFIED,
                quality = SpeechVoiceQuality.DEFAULT,
                isDefault = v.isDefault,
                isNetworkRequired = !v.isLocalService
            )
        }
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
        activeTexts.clear()
        if (supported) {
            try {
                WebText2SpeechBridge.stop()
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            }
        }
        state.markDisposed()
    }

    private fun handleBridgeEvent(
        eventType: String,
        utteranceId: String,
        charIndex: Int,
        charLength: Int,
        errorMsg: String
    ) {
        if (state.isDisposed) return
        val txt = when (eventType) {
            "COMPLETED", "CANCELLED", "ERROR" -> activeTexts.remove(utteranceId)
            else -> activeTexts[utteranceId]
        }
        val nextStatus = if (activeTexts.isEmpty()) SpeechStatus.IDLE else SpeechStatus.SPEAKING
        when (eventType) {
            "STARTED" -> state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.STARTED,
                    utteranceId = utteranceId,
                    text = txt,
                    status = SpeechStatus.SPEAKING
                )
            )
            "PAUSED" -> state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.PAUSED,
                    utteranceId = utteranceId,
                    text = txt,
                    status = SpeechStatus.PAUSED
                )
            )
            "RESUMED" -> state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.RESUMED,
                    utteranceId = utteranceId,
                    text = txt,
                    status = SpeechStatus.SPEAKING
                )
            )
            "COMPLETED" -> state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.COMPLETED,
                    utteranceId = utteranceId,
                    text = txt,
                    status = nextStatus
                )
            )
            "CANCELLED" -> state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    text = txt,
                    status = nextStatus
                )
            )
            "ERROR" -> state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = utteranceId,
                    text = txt,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = errorMsg.ifBlank { "Web SpeechSynthesis error." }
                )
            )
            "BOUNDARY" -> state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.BOUNDARY,
                    utteranceId = utteranceId,
                    text = txt,
                    charIndex = if (charIndex >= 0) charIndex else null,
                    charLength = if (charLength >= 0) charLength else null,
                    status = SpeechStatus.SPEAKING
                )
            )
        }
    }

    private fun ensureOperational() {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (state.isDisposed) {
            throw Text2SpeechException(
                message = "WebText2SpeechImpl has been disposed.",
                errorCode = Text2SpeechErrorCode.DISPOSED
            )
        }
    }
}
