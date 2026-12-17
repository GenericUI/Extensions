package com.nexustools.genericui.ext.text2speech.webview

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException

/**
 * [WebViewFeaturePlugin] (`genericui.text2speech`) bridging W3C `window.speechSynthesis`,
 * `SpeechSynthesisUtterance`, `SpeechSynthesisVoice`, and `SpeechSynthesisEvent` to host
 * [Text2Speech] over IPC.
 */
class Text2SpeechWebViewFeaturePlugin : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_TEXT_TO_SPEECH
    override val defaultEnabled: Boolean = false

    private data class UtteranceBinding(
        val webViewId: String,
        val clientUtteranceId: String
    )

    private val logger = NullLogger("genericui:text2speech:webview")
    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val utteranceBindingsByEngineId = LinkedHashMap<String, UtteranceBinding>()
    private val queuedOrderByWebView = LinkedHashMap<String, MutableList<String>>()
    private var pendingSpeakBinding: UtteranceBinding? = null
    private var attachedEngine: Text2SpeechEngine? = null
    private var attachedListenerDisposable: Disposable? = null

    private inline fun <T> withLock(block: () -> T): T = lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        NjsSpeechSynthesisBridge(context).install()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        withLock {
            activeContextsByWebView[context.webViewId] = context
            queuedOrderByWebView.getOrPut(context.webViewId) { ArrayList() }
        }
        ensureEngineListenerAttached()
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val hadActiveUtterances = withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            val removed = queuedOrderByWebView.remove(context.webViewId)?.isNotEmpty() == true
            utteranceBindingsByEngineId.entries.removeAll { it.value.webViewId == context.webViewId }
            removed
        }
        if (hadActiveUtterances && Text2Speech.isSupported()) {
            try {
                Text2Speech.stop()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed stopping Text2Speech on WebView detach:", t.message ?: t)
            }
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_VOICES -> handleGetVoices()
        CMD_STATE -> handleGetState(context)
        CMD_SPEAK -> handleSpeak(payload, context)
        CMD_CANCEL -> handleCancel(context)
        CMD_PAUSE -> handlePause()
        CMD_RESUME -> handleResume()
        else -> null
    }

    private fun ensureEngineListenerAttached(): Text2SpeechEngine {
        val engine = Text2Speech.defaultEngine()
        var oldDisposable: Disposable? = null
        val needAttach = withLock {
            if (attachedEngine !== engine || attachedListenerDisposable?.isDisposed == true) {
                oldDisposable = attachedListenerDisposable
                attachedEngine = engine
                attachedListenerDisposable = null
                true
            } else {
                false
            }
        }
        try {
            oldDisposable?.dispose()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed disposing previous TTS engine listener:", t.message ?: t)
        }
        if (needAttach && !engine.isDisposed) {
            val disp = engine.addListener(Text2SpeechListener { event ->
                onEngineEvent(event)
            })
            withLock {
                if (attachedEngine === engine) {
                    attachedListenerDisposable = disp
                } else {
                    disp.dispose()
                }
            }
        }
        return engine
    }

    private fun onEngineEvent(event: Text2SpeechEvent) {
        val engineId = event.utteranceId ?: return
        var targetContext: WebViewHostPluginContext? = null
        var clientUtteranceId: String? = null
        val isTerminal = event.type == Text2SpeechEventType.COMPLETED ||
            event.type == Text2SpeechEventType.CANCELLED ||
            event.type == Text2SpeechEventType.ERROR

        withLock {
            val binding = utteranceBindingsByEngineId[engineId] ?: pendingSpeakBinding?.also {
                utteranceBindingsByEngineId[engineId] = it
                queuedOrderByWebView.getOrPut(it.webViewId) { ArrayList() }.let { q ->
                    if (engineId !in q) q.add(engineId)
                }
            }
            if (binding != null) {
                targetContext = activeContextsByWebView[binding.webViewId]
                clientUtteranceId = binding.clientUtteranceId
                if (isTerminal) {
                    utteranceBindingsByEngineId.remove(engineId)
                    queuedOrderByWebView[binding.webViewId]?.remove(engineId)
                }
            }
        }

        val ctx = targetContext ?: return
        val clientId = clientUtteranceId ?: return
        val w3cType = when (event.type) {
            Text2SpeechEventType.STARTED -> "start"
            Text2SpeechEventType.PAUSED -> "pause"
            Text2SpeechEventType.RESUMED -> "resume"
            Text2SpeechEventType.COMPLETED,
            Text2SpeechEventType.CANCELLED -> "end"
            Text2SpeechEventType.ERROR -> "error"
            Text2SpeechEventType.BOUNDARY -> "boundary"
            Text2SpeechEventType.STATUS_CHANGED -> return
        }

        val evtFields = linkedMapOf<String, BinaryValue>(
            "utteranceId" to BinaryValue.ofString(clientId),
            "type" to BinaryValue.ofString(w3cType),
            "charIndex" to BinaryValue.ofInt(event.charIndex ?: 0),
            "charLength" to BinaryValue.ofInt(event.charLength ?: 0),
            "status" to BinaryValue.ofString(event.status.name)
        )
        if (event.type == Text2SpeechEventType.ERROR) {
            evtFields["error"] = BinaryValue.ofString(mapErrorCodeToW3c(event.errorCode))
            evtFields["message"] = BinaryValue.ofString(event.errorMessage.orEmpty())
        }
        ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_UTTERANCE, BinaryValue.ofObject(evtFields))
    }

    private fun handleGetVoices(): BinaryValue {
        if (!Text2Speech.isSupported()) {
            return BinaryValue.ofArray(emptyList())
        }
        ensureEngineListenerAttached()
        val voices = try {
            Text2Speech.listVoices()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed listing TTS voices:", t.message ?: t)
            emptyList()
        }
        val encoded = voices.map { v ->
            BinaryValue.ofObject(
                linkedMapOf(
                    "voiceURI" to BinaryValue.ofString(v.id),
                    "name" to BinaryValue.ofString(v.name),
                    "lang" to BinaryValue.ofString(v.languageTag),
                    "localService" to BinaryValue.ofBoolean(!v.isNetworkRequired),
                    "default" to BinaryValue.ofBoolean(v.isDefault)
                )
            )
        }
        return BinaryValue.ofArray(encoded)
    }

    private fun handleGetState(context: WebViewHostPluginContext): BinaryValue {
        val supported = Text2Speech.isSupported()
        val status = if (supported) {
            try {
                Text2Speech.defaultEngine().status
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed reading TTS engine status:", t.message ?: t)
                SpeechStatus.ERROR
            }
        } else {
            SpeechStatus.UNSUPPORTED
        }
        val queueSize = withLock { queuedOrderByWebView[context.webViewId]?.size ?: 0 }
        val paused = status == SpeechStatus.PAUSED
        val speaking = status == SpeechStatus.SPEAKING || paused || queueSize > 0
        val pending = queueSize > 1
        return BinaryValue.ofObject(
            linkedMapOf(
                "speaking" to BinaryValue.ofBoolean(speaking),
                "pending" to BinaryValue.ofBoolean(pending),
                "paused" to BinaryValue.ofBoolean(paused)
            )
        )
    }

    private fun handleSpeak(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val clientUtteranceId = payload?.get("utteranceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return speakError("invalid-argument", "Utterance id is required")
        if (!Text2Speech.isSupported()) {
            return speakError("synthesis-unavailable", "Text-to-speech is not supported on this backend")
        }

        val engine = ensureEngineListenerAttached()
        val text = payload["text"]?.asString().orEmpty()
        val lang = payload["lang"]?.asString()?.takeIf { it.isNotBlank() }
        val voiceId = payload["voiceURI"]?.asString()?.takeIf { it.isNotBlank() }
        val rate = payload["rate"]?.asDouble()?.toFloat()
        val pitch = payload["pitch"]?.asDouble()?.toFloat()
        val volume = payload["volume"]?.asDouble()?.toFloat()

        val options = try {
            SpeechOptions(
                voiceId = voiceId,
                languageTag = lang,
                rate = rate,
                pitch = pitch,
                volume = volume,
                queueMode = SpeechQueueMode.QUEUE
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            return speakError("invalid-argument", t.message ?: "Invalid speech synthesis options")
        }

        val binding = UtteranceBinding(webViewId = context.webViewId, clientUtteranceId = clientUtteranceId)
        withLock {
            pendingSpeakBinding = binding
        }
        return try {
            val handle = engine.speak(text, options)
            withLock {
                pendingSpeakBinding = null
                if (!handle.isDone) {
                    utteranceBindingsByEngineId[handle.id] = binding
                    queuedOrderByWebView.getOrPut(context.webViewId) { ArrayList() }.let { q ->
                        if (handle.id !in q) q.add(handle.id)
                    }
                }
            }
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "engineUtteranceId" to BinaryValue.ofString(handle.id)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            withLock {
                pendingSpeakBinding = null
            }
            speakError("synthesis-failed", t.message ?: "Text-to-speech speak failed")
        }
    }

    private fun handleCancel(context: WebViewHostPluginContext): BinaryValue {
        if (Text2Speech.isSupported()) {
            try {
                Text2Speech.stop()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed stopping TTS during cancel:", t.message ?: t)
            }
        }
        withLock {
            utteranceBindingsByEngineId.entries.removeAll { it.value.webViewId == context.webViewId }
            queuedOrderByWebView[context.webViewId]?.clear()
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handlePause(): BinaryValue {
        if (!Text2Speech.isSupported()) return BinaryValue.ofBoolean(false)
        return try {
            Text2Speech.defaultEngine().pause()
            BinaryValue.ofBoolean(true)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed pausing TTS:", t.message ?: t)
            BinaryValue.ofBoolean(false)
        }
    }

    private fun handleResume(): BinaryValue {
        if (!Text2Speech.isSupported()) return BinaryValue.ofBoolean(false)
        return try {
            Text2Speech.defaultEngine().resume()
            BinaryValue.ofBoolean(true)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed resuming TTS:", t.message ?: t)
            BinaryValue.ofBoolean(false)
        }
    }

    private fun speakError(code: String, message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "error" to BinaryValue.ofString(code),
            "message" to BinaryValue.ofString(message)
        )
    )

    private fun mapErrorCodeToW3c(code: Text2SpeechErrorCode?): String = when (code) {
        Text2SpeechErrorCode.UNSUPPORTED,
        Text2SpeechErrorCode.NOT_INITIALIZED -> "synthesis-unavailable"
        Text2SpeechErrorCode.INVALID_OPTIONS -> "invalid-argument"
        Text2SpeechErrorCode.VOICE_NOT_FOUND -> "voice-unavailable"
        Text2SpeechErrorCode.CANCELLED -> "canceled"
        Text2SpeechErrorCode.ENGINE_FAILURE,
        Text2SpeechErrorCode.DISPOSED,
        null -> "synthesis-failed"
    }

    companion object {
        const val PLUGIN_ID: String = "genericui.text2speech"
        const val CMD_VOICES: String = "voices"
        const val CMD_STATE: String = "state"
        const val CMD_SPEAK: String = "speak"
        const val CMD_CANCEL: String = "cancel"
        const val CMD_PAUSE: String = "pause"
        const val CMD_RESUME: String = "resume"
        const val EVT_UTTERANCE: String = "utterance"
    }
}
