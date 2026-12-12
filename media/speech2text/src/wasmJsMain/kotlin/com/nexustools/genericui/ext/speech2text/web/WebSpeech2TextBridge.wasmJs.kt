@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.speech2text.web

@JsFun("() => typeof window !== 'undefined' && window !== null && (typeof window.SpeechRecognition === 'function' || typeof window.webkitSpeechRecognition === 'function')")
private external fun wasmS2tIsSupported(): Boolean

@JsFun("(sessionId, lang, continuous, interimResults, maxAlternatives, encodedGrammars, onEvent) => { " +
    "if (typeof window === 'undefined' || !window) return; " +
    "const Ctor = window.SpeechRecognition || window.webkitSpeechRecognition; " +
    "if (typeof Ctor !== 'function') return; " +
    "if (!window.__genericUiS2tSessions) window.__genericUiS2tSessions = {}; " +
    "const rec = new Ctor(); " +
    "if (lang) rec.lang = lang; " +
    "rec.continuous = !!continuous; " +
    "rec.interimResults = !!interimResults; " +
    "rec.maxAlternatives = maxAlternatives > 0 ? maxAlternatives : 1; " +
    "if (encodedGrammars) { " +
    "  const GCtor = window.SpeechGrammarList || window.webkitSpeechGrammarList; " +
    "  if (typeof GCtor === 'function') { " +
    "    const list = new GCtor(); " +
    "    for (const entry of encodedGrammars.split('\\u001E')) { " +
    "      const p = entry.split('\\u001F'); " +
    "      if (p.length >= 2 && p[1]) list.addFromString(p[1], Number(p[0]) || 1.0); " +
    "    } " +
    "    rec.grammars = list; " +
    "  } " +
    "} " +
    "rec.onstart = () => onEvent('start', 0, '', '', ''); " +
    "rec.onaudiostart = () => onEvent('audiostart', 0, '', '', ''); " +
    "rec.onsoundstart = () => onEvent('soundstart', 0, '', '', ''); " +
    "rec.onspeechstart = () => onEvent('speechstart', 0, '', '', ''); " +
    "rec.onspeechend = () => onEvent('speechend', 0, '', '', ''); " +
    "rec.onsoundend = () => onEvent('soundend', 0, '', '', ''); " +
    "rec.onaudioend = () => onEvent('audioend', 0, '', '', ''); " +
    "rec.onnomatch = () => onEvent('nomatch', 0, '', '', ''); " +
    "rec.onerror = (ev) => onEvent('error', 0, '', String((ev && ev.error) || 'service-not-allowed'), String((ev && ev.message) || '')); " +
    "rec.onend = () => { delete window.__genericUiS2tSessions[sessionId]; onEvent('end', 0, '', '', ''); }; " +
    "rec.onresult = (ev) => { " +
    "  const rIdx = (ev && typeof ev.resultIndex === 'number') ? ev.resultIndex : 0; " +
    "  const resList = ev && ev.results; " +
    "  const len = resList ? (resList.length || 0) : 0; " +
    "  const items = []; " +
    "  for (let i = 0; i < len; i++) { " +
    "    const it = resList[i]; if (!it) continue; " +
    "    const parts = [it.isFinal ? '1' : '0']; " +
    "    const alen = it.length || 0; " +
    "    for (let j = 0; j < alen; j++) { " +
    "      const alt = it[j]; if (!alt) continue; " +
    "      const conf = (typeof alt.confidence === 'number') ? alt.confidence : 1.0; " +
    "      parts.push(String(conf) + '\\u001F' + String(alt.transcript || '')); " +
    "    } " +
    "    items.push(parts.join('\\u001E')); " +
    "  } " +
    "  onEvent('result', rIdx, items.join('\\u001D'), '', ''); " +
    "}; " +
    "window.__genericUiS2tSessions[sessionId] = rec; " +
    "rec.start(); " +
    "}")
private external fun wasmS2tStart(
    sessionId: String,
    lang: String,
    continuous: Boolean,
    interimResults: Boolean,
    maxAlternatives: Int,
    encodedGrammars: String,
    onEvent: (String, Int, String, String, String) -> Unit
)

@JsFun("(sessionId) => { const s = window.__genericUiS2tSessions && window.__genericUiS2tSessions[sessionId]; if (s) s.stop(); }")
private external fun wasmS2tStop(sessionId: String)

@JsFun("(sessionId) => { const s = window.__genericUiS2tSessions && window.__genericUiS2tSessions[sessionId]; if (s) s.abort(); }")
private external fun wasmS2tAbort(sessionId: String)

internal actual object WebSpeech2TextBridge {
    actual fun isSupported(): Boolean = wasmS2tIsSupported()

    actual fun start(
        sessionId: String,
        lang: String,
        continuous: Boolean,
        interimResults: Boolean,
        maxAlternatives: Int,
        encodedGrammars: String,
        onEvent: (
            eventType: String,
            resultIndex: Int,
            encodedResults: String,
            errorName: String,
            errorMessage: String
        ) -> Unit
    ) {
        wasmS2tStart(sessionId, lang, continuous, interimResults, maxAlternatives, encodedGrammars, onEvent)
    }

    actual fun stop(sessionId: String) = wasmS2tStop(sessionId)

    actual fun abort(sessionId: String) = wasmS2tAbort(sessionId)
}
