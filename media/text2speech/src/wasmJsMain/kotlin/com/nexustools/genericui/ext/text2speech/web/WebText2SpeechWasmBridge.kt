@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.text2speech.web

@JsFun("() => typeof window !== 'undefined' && window !== null && typeof window.speechSynthesis !== 'undefined' && window.speechSynthesis !== null && typeof SpeechSynthesisUtterance !== 'undefined'")
private external fun wasmTtsIsSupported(): Boolean

@JsFun("() => { " +
    "if (typeof window === 'undefined' || !window || !window.speechSynthesis) return ''; " +
    "const voices = window.speechSynthesis.getVoices ? window.speechSynthesis.getVoices() : []; " +
    "const out = []; " +
    "for (let i = 0; i < voices.length; i++) { " +
    "  const v = voices[i]; if (!v) continue; " +
    "  const id = String(v.voiceURI || v.name || ''); if (!id) continue; " +
    "  const name = String(v.name || id); " +
    "  const lang = String(v.lang || 'und'); " +
    "  const def = v.default ? '1' : '0'; " +
    "  const loc = (v.localService !== false) ? '1' : '0'; " +
    "  out.push(id + '\\u001F' + name + '\\u001F' + lang + '\\u001F' + def + '\\u001F' + loc); " +
    "} " +
    "return out.join('\\u001E'); " +
    "}")
private external fun wasmTtsListVoicesEncoded(): String

@JsFun("(utteranceId, text, voiceId, languageTag, rate, pitch, volume, flush, onEvent) => { " +
    "if (typeof window === 'undefined' || !window || !window.speechSynthesis || typeof SpeechSynthesisUtterance === 'undefined') return; " +
    "const synth = window.speechSynthesis; " +
    "if (!window.__genericUiTtsUtterances) window.__genericUiTtsUtterances = {}; " +
    "if (flush) { window.__genericUiTtsUtterances = {}; synth.cancel(); } " +
    "const utt = new SpeechSynthesisUtterance(text); " +
    "if (voiceId && synth.getVoices) { " +
    "  const voices = synth.getVoices(); " +
    "  const target = voiceId.toLowerCase(); " +
    "  for (let i = 0; i < voices.length; i++) { " +
    "    const v = voices[i]; if (!v) continue; " +
    "    if (String(v.voiceURI || '').toLowerCase() === target || String(v.name || '').toLowerCase() === target) { utt.voice = v; break; } " +
    "  } " +
    "} " +
    "if (languageTag) utt.lang = languageTag; " +
    "if (rate > 0) utt.rate = rate; " +
    "if (pitch > 0) utt.pitch = pitch; " +
    "if (volume >= 0) utt.volume = volume; " +
    "utt.onstart = () => onEvent('STARTED', utteranceId, -1, -1, ''); " +
    "utt.onpause = () => onEvent('PAUSED', utteranceId, -1, -1, ''); " +
    "utt.onresume = () => onEvent('RESUMED', utteranceId, -1, -1, ''); " +
    "utt.onend = () => { delete window.__genericUiTtsUtterances[utteranceId]; onEvent('COMPLETED', utteranceId, -1, -1, ''); }; " +
    "utt.onerror = (ev) => { " +
    "  delete window.__genericUiTtsUtterances[utteranceId]; " +
    "  const err = (ev && typeof ev.error === 'string') ? ev.error : 'synthesis-error'; " +
    "  if (err === 'canceled' || err === 'interrupted') { onEvent('CANCELLED', utteranceId, -1, -1, ''); } " +
    "  else { onEvent('ERROR', utteranceId, -1, -1, err); } " +
    "}; " +
    "utt.onboundary = (ev) => { " +
    "  const idx = (ev && typeof ev.charIndex === 'number') ? ev.charIndex : -1; " +
    "  const len = (ev && typeof ev.charLength === 'number') ? ev.charLength : -1; " +
    "  onEvent('BOUNDARY', utteranceId, idx, len, ''); " +
    "}; " +
    "window.__genericUiTtsUtterances[utteranceId] = utt; " +
    "synth.speak(utt); " +
    "}")
private external fun wasmTtsSpeak(
    utteranceId: String,
    text: String,
    voiceId: String,
    languageTag: String,
    rate: Double,
    pitch: Double,
    volume: Double,
    flush: Boolean,
    onEvent: (String, String, Int, Int, String) -> Unit
)

@JsFun("() => { if (typeof window !== 'undefined' && window && window.speechSynthesis) window.speechSynthesis.pause(); }")
private external fun wasmTtsPause()

@JsFun("() => { if (typeof window !== 'undefined' && window && window.speechSynthesis) window.speechSynthesis.resume(); }")
private external fun wasmTtsResume()

@JsFun("() => { if (typeof window !== 'undefined' && window && window.speechSynthesis) { window.__genericUiTtsUtterances = {}; window.speechSynthesis.cancel(); } }")
private external fun wasmTtsStop()

internal actual object WebText2SpeechBridge {
    actual fun isSupported(): Boolean = wasmTtsIsSupported()

    actual fun listVoices(): List<WebSpeechVoiceInfo> {
        if (!isSupported()) return emptyList()
        val raw = wasmTtsListVoicesEncoded()
        if (raw.isEmpty()) return emptyList()
        return raw.split('\u001E').mapNotNull { entry ->
            val parts = entry.split('\u001F')
            if (parts.size < 5) return@mapNotNull null
            WebSpeechVoiceInfo(
                id = parts[0],
                name = parts[1],
                languageTag = parts[2],
                isDefault = parts[3] == "1",
                isLocalService = parts[4] == "1"
            )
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
        wasmTtsSpeak(utteranceId, text, voiceId, languageTag, rate, pitch, volume, flush, onEvent)
    }

    actual fun pause() = wasmTtsPause()

    actual fun resume() = wasmTtsResume()

    actual fun stop() = wasmTtsStop()
}
