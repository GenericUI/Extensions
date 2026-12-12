package com.nexustools.genericui.ext.speech2text.web

internal actual object WebSpeech2TextBridge {
    private val sessions = mutableMapOf<String, dynamic>()

    actual fun isSupported(): Boolean =
        js("typeof window !== 'undefined' && window !== null && (typeof window.SpeechRecognition === 'function' || typeof window.webkitSpeechRecognition === 'function')") as Boolean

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
        if (!isSupported()) return
        val ctor: dynamic = js("window.SpeechRecognition || window.webkitSpeechRecognition")
        val rec: dynamic = js("new ctor()")
        if (lang.isNotBlank()) rec.lang = lang
        rec.continuous = continuous
        rec.interimResults = interimResults
        rec.maxAlternatives = maxAlternatives
        if (encodedGrammars.isNotEmpty()) {
            val gCtor: dynamic = js("window.SpeechGrammarList || window.webkitSpeechGrammarList || null")
            if (gCtor != null) {
                val list: dynamic = js("new gCtor()")
                for (entry in encodedGrammars.split('\u001E')) {
                    val parts = entry.split('\u001F')
                    if (parts.size >= 2 && parts[1].isNotEmpty()) {
                        val w = parts[0].toDoubleOrNull() ?: 1.0
                        list.addFromString(parts[1], w)
                    }
                }
                rec.grammars = list
            }
        }

        rec.onstart = { _: dynamic -> onEvent("start", 0, "", "", "") }
        rec.onaudiostart = { _: dynamic -> onEvent("audiostart", 0, "", "", "") }
        rec.onsoundstart = { _: dynamic -> onEvent("soundstart", 0, "", "", "") }
        rec.onspeechstart = { _: dynamic -> onEvent("speechstart", 0, "", "", "") }
        rec.onspeechend = { _: dynamic -> onEvent("speechend", 0, "", "", "") }
        rec.onsoundend = { _: dynamic -> onEvent("soundend", 0, "", "", "") }
        rec.onaudioend = { _: dynamic -> onEvent("audioend", 0, "", "", "") }
        rec.onnomatch = { _: dynamic -> onEvent("nomatch", 0, "", "", "") }
        rec.onerror = { ev: dynamic ->
            val err = (ev?.error as? String) ?: "service-not-allowed"
            val msg = (ev?.message as? String) ?: ""
            onEvent("error", 0, "", err, msg)
        }
        rec.onend = { _: dynamic ->
            sessions.remove(sessionId)
            onEvent("end", 0, "", "", "")
        }
        rec.onresult = { ev: dynamic ->
            val rIdx = (ev?.resultIndex as? Number)?.toInt() ?: 0
            val resList: dynamic = ev?.results
            val len = (resList?.length as? Number)?.toInt() ?: 0
            val encodedItems = ArrayList<String>(len)
            for (i in 0 until len) {
                val item: dynamic = resList[i] ?: continue
                val isFinal = (item.isFinal as? Boolean) == true
                val altLen = (item.length as? Number)?.toInt() ?: 0
                val parts = ArrayList<String>(altLen + 1)
                parts.add(if (isFinal) "1" else "0")
                for (j in 0 until altLen) {
                    val alt: dynamic = item[j] ?: continue
                    val conf = (alt.confidence as? Number)?.toDouble() ?: 1.0
                    val tr = (alt.transcript as? String) ?: ""
                    parts.add("$conf\u001F$tr")
                }
                encodedItems.add(parts.joinToString("\u001E"))
            }
            onEvent("result", rIdx, encodedItems.joinToString("\u001D"), "", "")
        }

        sessions[sessionId] = rec
        rec.start()
    }

    actual fun stop(sessionId: String) {
        sessions[sessionId]?.stop()
    }

    actual fun abort(sessionId: String) {
        sessions[sessionId]?.abort()
    }
}
