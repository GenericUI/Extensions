package com.nexustools.genericui.ext.speech2text.webview

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.speech2text.Speech2TextException
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechGrammar
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognizer
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException

/**
 * [WebViewFeaturePlugin] (`genericui.speech2text`) bridging W3C `SpeechRecognition` /
 * `webkitSpeechRecognition` and related Web Speech Recognition interfaces to host
 * [com.nexustools.genericui.ext.speech2text.Speech2TextExtension] over IPC.
 */
class Speech2TextWebViewFeaturePlugin : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_SPEECH2TEXT
    override val defaultEnabled: Boolean = false

    private data class HostRecognitionSession(
        val webViewId: String,
        val recognitionId: String,
        val recognizer: SpeechRecognizer,
        var listenerDisposable: Disposable? = null
    )

    private val logger = NullLogger("genericui:speech2text:webview")
    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val sessionsByRecognitionId = LinkedHashMap<String, HostRecognitionSession>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsSpeechRecognitionBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsSpeechRecognitionBridge>()

    private inline fun <T> withLock(block: () -> T): T = lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsSpeechRecognitionBridge(context)
        withLock {
            bridgesByRuntime[context.runtime] = bridge
            bridgesByEngine[context.engine] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return bridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        val bridge = withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        withLock {
            activeContextsByWebView[context.webViewId] = context
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val sessionsToAbort = withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            val matching = sessionsByRecognitionId.values.filter { it.webViewId == context.webViewId }
            for (s in matching) {
                sessionsByRecognitionId.remove(s.recognitionId)
            }
            matching
        }
        for (s in sessionsToAbort) {
            cleanupHostSession(s, abortActive = true)
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_START -> handleStart(payload, context)
        CMD_STOP -> handleStop(payload, context)
        CMD_ABORT -> handleAbort(payload, context)
        CMD_ABORT_ALL -> handleAbortAll(context)
        else -> null
    }

    private fun handleStart(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val recognitionId = payload?.get("recognitionId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return errorReply("aborted", "recognitionId is required")

        val alreadyRunning = withLock {
            activeContextsByWebView[context.webViewId] = context
            sessionsByRecognitionId.containsKey(recognitionId)
        }
        if (alreadyRunning) {
            return errorReply("invalid-state", "SpeechRecognition has already started.")
        }

        val lang = payload["lang"]?.asString().orEmpty()
        val continuous = payload["continuous"]?.asBoolean(false) ?: false
        val interimResults = payload["interimResults"]?.asBoolean(false) ?: false
        val maxAlternatives = (payload["maxAlternatives"]?.asInt() ?: 1).coerceAtLeast(1)
        val config = try {
            val grammarsList = ArrayList<SpeechGrammar>()
            val rawGrammars = payload["grammars"]
            if (rawGrammars != null && rawGrammars.isArray) {
                for (item in rawGrammars.arrayElements) {
                    val src = item["src"]?.asString().orEmpty()
                    if (src.isEmpty()) continue
                    val weight = (item["weight"]?.asDouble() ?: 1.0).toFloat().coerceAtLeast(0f)
                    grammarsList.add(SpeechGrammar(src = src, weight = weight))
                }
            }

            SpeechRecognitionConfig(
                lang = lang,
                continuous = continuous,
                interimResults = interimResults,
                maxAlternatives = maxAlternatives,
                grammars = grammarsList
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            val code = (t as? Speech2TextException)?.errorCode?.w3cName ?: "bad-grammar"
            return errorReply(code, t.message ?: "Invalid SpeechRecognition configuration.")
        }

        val recognizer = SpeechRecognizer()
        val session = HostRecognitionSession(
            webViewId = context.webViewId,
            recognitionId = recognitionId,
            recognizer = recognizer
        )
        session.listenerDisposable = recognizer.addListener(Speech2TextListener { event ->
            forwardEventToWorker(session, event)
        })
        withLock {
            sessionsByRecognitionId[recognitionId] = session
        }

        return try {
            recognizer.start(config)
            BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            withLock {
                sessionsByRecognitionId.remove(recognitionId)
            }
            cleanupHostSession(session, abortActive = false)
            val code = (t as? Speech2TextException)?.errorCode?.w3cName ?: "service-not-allowed"
            errorReply(code, t.message ?: "Failed to start speech recognition.")
        }
    }

    private fun handleStop(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val recognitionId = payload?.get("recognitionId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.ofBoolean(false)
        val session = withLock {
            sessionsByRecognitionId[recognitionId]?.takeIf { it.webViewId == context.webViewId }
        } ?: return BinaryValue.ofBoolean(false)
        try {
            session.recognizer.stop()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed stopping speech recognition '$recognitionId':", t.message ?: t)
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleAbort(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val recognitionId = payload?.get("recognitionId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.ofBoolean(false)
        val session = withLock {
            sessionsByRecognitionId[recognitionId]?.takeIf { it.webViewId == context.webViewId }
        } ?: return BinaryValue.ofBoolean(false)
        try {
            session.recognizer.abort()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed aborting speech recognition '$recognitionId':", t.message ?: t)
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleAbortAll(context: WebViewHostPluginContext): BinaryValue {
        val sessions = withLock {
            sessionsByRecognitionId.values.filter { it.webViewId == context.webViewId }.also { list ->
                for (s in list) {
                    sessionsByRecognitionId.remove(s.recognitionId)
                }
            }
        }
        for (s in sessions) {
            cleanupHostSession(s, abortActive = true)
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun forwardEventToWorker(
        session: HostRecognitionSession,
        event: SpeechRecognitionEvent
    ) {
        val targetContext = withLock {
            val activeCtx = activeContextsByWebView[session.webViewId]
            if (event.kind == SpeechRecognitionEventKind.END) {
                sessionsByRecognitionId.remove(session.recognitionId)
            }
            activeCtx
        }

        if (targetContext != null) {
            val encodedResults = event.results.map { item ->
                val encodedAlts = item.alternatives.map { alt ->
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "transcript" to BinaryValue.ofString(alt.transcript),
                            "confidence" to BinaryValue.ofDouble(alt.confidence.toDouble())
                        )
                    )
                }
                BinaryValue.ofObject(
                    linkedMapOf(
                        "isFinal" to BinaryValue.ofBoolean(item.isFinal),
                        "alternatives" to BinaryValue.ofArray(encodedAlts)
                    )
                )
            }

            val fields = linkedMapOf<String, BinaryValue>(
                "recognitionId" to BinaryValue.ofString(session.recognitionId),
                "type" to BinaryValue.ofString(event.kind.w3cName),
                "resultIndex" to BinaryValue.ofInt(event.resultIndex),
                "results" to BinaryValue.ofArray(encodedResults)
            )
            if (event.interpretation != null) {
                fields["interpretation"] = BinaryValue.ofString(event.interpretation.toString())
            }
            if (event.kind == SpeechRecognitionEventKind.ERROR) {
                val errStr = (event.errorCode ?: SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED).w3cName
                fields["error"] = BinaryValue.ofString(errStr)
                fields["message"] = BinaryValue.ofString(event.errorMessage.orEmpty())
            }
            targetContext.emitWorkerPluginEvent(PLUGIN_ID, EVT_RECOGNITION, BinaryValue.ofObject(fields))
        }

        if (event.kind == SpeechRecognitionEventKind.END) {
            cleanupHostSession(session, abortActive = false)
        }
    }

    private fun cleanupHostSession(session: HostRecognitionSession, abortActive: Boolean) {
        if (abortActive) {
            try {
                session.recognizer.abort()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed aborting recognizer during cleanup:", t.message ?: t)
            }
        }
        try {
            session.listenerDisposable?.dispose()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed disposing speech2text listener during cleanup:", t.message ?: t)
        }
        session.listenerDisposable = null
        try {
            session.recognizer.dispose()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed disposing SpeechRecognizer during cleanup:", t.message ?: t)
        }
    }

    private fun errorReply(code: String, message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "error" to BinaryValue.ofString(code),
            "message" to BinaryValue.ofString(message)
        )
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.speech2text"
        const val CMD_START: String = "start"
        const val CMD_STOP: String = "stop"
        const val CMD_ABORT: String = "abort"
        const val CMD_ABORT_ALL: String = "abortAll"
        const val EVT_RECOGNITION: String = "recognition"
    }
}
