package com.nexustools.genericui.ext.speech2text.web

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * Web (`jsMain` & `wasmJsMain`) [Speech2TextProvider] delegating to browser `SpeechRecognition`
 * / `webkitSpeechRecognition` via [WebSpeech2TextBridge].
 */
internal class WebSpeech2TextProvider : Speech2TextProvider {

    override val backendId: String = "web-speechrecognition"

    override val isSupported: Boolean
        get() = try {
            WebSpeech2TextBridge.isSupported()
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            false
        }

    override val unavailableReason: String?
        get() = if (isSupported) {
            null
        } else {
            "Browser window.SpeechRecognition / webkitSpeechRecognition API is unavailable."
        }

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        if (!isSupported) {
            Speech2TextEventSupport.emitErrorAndEnd(
                listener = listener,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = unavailableReason ?: "Browser SpeechRecognition API is unavailable."
            )
            return
        }
        val encodedGrammars = config.grammars.joinToString("\u001E") { "${it.weight}\u001F${it.src}" }
        WebSpeech2TextBridge.start(
            sessionId = sessionId,
            lang = config.lang,
            continuous = config.continuous,
            interimResults = config.interimResults,
            maxAlternatives = config.maxAlternatives,
            encodedGrammars = encodedGrammars
        ) { eventType, resultIndex, encodedResults, errorName, errorMessage ->
            val kind = SpeechRecognitionEventKind.entries.firstOrNull { it.w3cName == eventType }
                ?: return@start
            val results = if (kind == SpeechRecognitionEventKind.RESULT) {
                decodeResults(encodedResults)
            } else {
                emptyList()
            }
            val code = if (kind == SpeechRecognitionEventKind.ERROR) {
                SpeechRecognitionErrorCode.fromW3cName(errorName) ?: SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
            } else {
                null
            }
            listener.onSpeechRecognitionEvent(
                SpeechRecognitionEvent(
                    kind = kind,
                    resultIndex = resultIndex,
                    results = results,
                    errorCode = code,
                    errorMessage = errorMessage.ifEmpty { null }
                )
            )
        }
    }

    override fun stop(sessionId: String) {
        if (isSupported) {
            WebSpeech2TextBridge.stop(sessionId)
        }
    }

    override fun abort(sessionId: String) {
        if (isSupported) {
            WebSpeech2TextBridge.abort(sessionId)
        }
    }

    private fun decodeResults(encoded: String): List<SpeechRecognitionResultItem> {
        if (encoded.isEmpty()) return emptyList()
        return encoded.split('\u001D').mapNotNull { resStr ->
            if (resStr.isEmpty()) return@mapNotNull null
            val parts = resStr.split('\u001E')
            val isFinal = parts.firstOrNull() == "1"
            val alts = parts.drop(1).mapNotNull { altStr ->
                val fields = altStr.split('\u001F')
                if (fields.size < 2) return@mapNotNull null
                val conf = (fields[0].toFloatOrNull() ?: 1.0f).coerceIn(0f, 1f)
                SpeechRecognitionAlternative(transcript = fields[1], confidence = conf)
            }
            if (alts.isEmpty()) null else SpeechRecognitionResultItem(isFinal = isFinal, alternatives = alts)
        }
    }
}
