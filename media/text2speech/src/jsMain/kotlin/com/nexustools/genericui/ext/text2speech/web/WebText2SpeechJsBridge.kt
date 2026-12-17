package com.nexustools.genericui.ext.text2speech.web

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

private val catchLogger = NullLogger("genericui:text2speech")

internal actual object WebText2SpeechBridge {
    private val activeUtterances = mutableMapOf<String, dynamic>()

    actual fun isSupported(): Boolean =
        js("typeof window !== 'undefined' && window !== null && typeof window.speechSynthesis !== 'undefined' && window.speechSynthesis !== null && typeof SpeechSynthesisUtterance !== 'undefined'") as Boolean

    actual fun listVoices(): List<WebSpeechVoiceInfo> {
        if (!isSupported()) return emptyList()
        return try {
            val synth: dynamic = js("window.speechSynthesis")
            val voices: dynamic = synth.getVoices()
            val len = (voices?.length as? Number)?.toInt() ?: 0
            val out = ArrayList<WebSpeechVoiceInfo>(len)
            for (i in 0 until len) {
                val v: dynamic = voices[i] ?: continue
                val id = (v.voiceURI as? String) ?: (v.name as? String) ?: ""
                if (id.isEmpty()) continue
                val name = (v.name as? String) ?: id
                val lang = (v.lang as? String) ?: "und"
                val isDef = (v.default as? Boolean) ?: false
                val isLocal = (v.localService as? Boolean) ?: true
                out.add(WebSpeechVoiceInfo(id, name, lang, isDef, isLocal))
            }
            out
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            emptyList()
        }
    }

    actual fun speak(
        utteranceId: String,
        text: String,
        voiceId: String,
        languageTag: String,
        rate: Double,
        pitch: Double,
        volume: Double,
        flush: Boolean,
        onEvent: (eventType: String, utteranceId: String, charIndex: Int, charLength: Int, errorMsg: String) -> Unit
    ) {
        if (!isSupported()) return
        val synth: dynamic = js("window.speechSynthesis")
        if (flush) {
            activeUtterances.clear()
            synth.cancel()
        }
        val utt: dynamic = js("new SpeechSynthesisUtterance(text)")
        if (voiceId.isNotEmpty()) {
            val voices: dynamic = synth.getVoices()
            val len = (voices?.length as? Number)?.toInt() ?: 0
            for (i in 0 until len) {
                val v: dynamic = voices[i] ?: continue
                val uri = (v.voiceURI as? String) ?: ""
                val vName = (v.name as? String) ?: ""
                if (uri.equals(voiceId, ignoreCase = true) || vName.equals(voiceId, ignoreCase = true)) {
                    utt.voice = v
                    break
                }
            }
        }
        if (languageTag.isNotEmpty()) {
            utt.lang = languageTag
        }
        if (rate > 0.0) {
            utt.rate = rate
        }
        if (pitch > 0.0) {
            utt.pitch = pitch
        }
        if (volume >= 0.0) {
            utt.volume = volume
        }

        utt.onstart = { _: dynamic ->
            onEvent("STARTED", utteranceId, -1, -1, "")
        }
        utt.onpause = { _: dynamic ->
            onEvent("PAUSED", utteranceId, -1, -1, "")
        }
        utt.onresume = { _: dynamic ->
            onEvent("RESUMED", utteranceId, -1, -1, "")
        }
        utt.onend = { _: dynamic ->
            activeUtterances.remove(utteranceId)
            onEvent("COMPLETED", utteranceId, -1, -1, "")
        }
        utt.onerror = { ev: dynamic ->
            activeUtterances.remove(utteranceId)
            val errStr = (ev?.error as? String) ?: "synthesis-error"
            if (errStr == "canceled" || errStr == "interrupted") {
                onEvent("CANCELLED", utteranceId, -1, -1, "")
            } else {
                onEvent("ERROR", utteranceId, -1, -1, errStr)
            }
        }
        utt.onboundary = { ev: dynamic ->
            val idx = (ev?.charIndex as? Number)?.toInt() ?: -1
            val len = (ev?.charLength as? Number)?.toInt() ?: -1
            onEvent("BOUNDARY", utteranceId, idx, len, "")
        }

        activeUtterances[utteranceId] = utt
        synth.speak(utt)
    }

    actual fun pause() {
        if (isSupported()) {
            js("window.speechSynthesis.pause()")
        }
    }

    actual fun resume() {
        if (isSupported()) {
            js("window.speechSynthesis.resume()")
        }
    }

    actual fun stop() {
        if (isSupported()) {
            activeUtterances.clear()
            js("window.speechSynthesis.cancel()")
        }
    }
}
