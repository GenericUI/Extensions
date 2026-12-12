package com.nexustools.genericui.ext.speech2text.webview

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextExtension
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class FakeSpeech2TextWebViewProvider(
    override var isSupported: Boolean = true
) : Speech2TextProvider {

    data class StartCall(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener
    )

    override val backendId: String = "test-s2t-webview"
    override val unavailableReason: String?
        get() = if (isSupported) null else "Speech recognition unavailable in test."

    val startCalls = ArrayList<StartCall>()
    val stopCalls = ArrayList<String>()
    val abortCalls = ArrayList<String>()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        startCalls.add(StartCall(sessionId, config, listener))
        if (!isSupported) {
            Speech2TextEventSupport.emitErrorAndEnd(
                listener = listener,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = unavailableReason ?: "Service unavailable"
            )
            return
        }
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_START))
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_START))
    }

    override fun stop(sessionId: String) {
        stopCalls.add(sessionId)
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_END))
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_END))
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun abort(sessionId: String) {
        abortCalls.add(sessionId)
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        Speech2TextEventSupport.emitErrorAndEnd(
            listener = call.listener,
            errorCode = SpeechRecognitionErrorCode.ABORTED,
            errorMessage = "Recognition aborted"
        )
    }

    fun emitResult(
        sessionId: String,
        resultIndex: Int,
        results: List<SpeechRecognitionResultItem>,
        interpretation: Any? = null
    ) {
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        call.listener.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(
                kind = SpeechRecognitionEventKind.RESULT,
                resultIndex = resultIndex,
                results = results,
                interpretation = interpretation
            )
        )
    }

    fun emitError(sessionId: String, code: SpeechRecognitionErrorCode, message: String) {
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        Speech2TextEventSupport.emitErrorAndEnd(call.listener, code, message)
    }
}

private fun createS2tTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val speech2TextWebViewCompanionSuite: JestSuiteNode = jestSuite("Speech2TextWebViewCompanionTest") {

    beforeEach {
        Speech2TextExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)
        Speech2TextExtension.resetForTesting()
    }

    it("gates SpeechRecognition APIs when capabilities.speech2Text is false", timeoutMs = 15_000L) {
        Speech2TextWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createS2tTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SPEECH2TEXT to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                "typeof SpeechRecognition + '|' + typeof webkitSpeechRecognition + '|' + typeof SpeechGrammarList + '|' + typeof SpeechRecognitionEvent"
            ).second
            expect(res).toEqual("undefined|undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges SpeechRecognition, SpeechGrammarList, interim and final results, stop/abort, navigation reset, and error events", timeoutMs = 15_000L) {
        val fakeProvider = FakeSpeech2TextWebViewProvider(isSupported = true)
        Speech2TextExtension.installProviderOverrideForTests(fakeProvider)
        Speech2TextWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)
            ?: throw AssertionError("Expected Speech2TextWebViewFeaturePlugin registered")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-s2t-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createS2tTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SPEECH2TEXT to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            // Load HTML after init to verify onDocumentDisposed does NOT permanently break the bridge
            runtime.loadHtml("<html><body></body></html>", "https://s2t.test/")

            val setupCheck = runtime.evaluateJavaScript(
                """
                (function() {
                  var gl = new SpeechGrammarList();
                  gl.addFromString('#JSGF V1.0; grammar colors; public <color> = red | blue;', 0.8);
                  gl.addFromURI('https://s2t.test/commands.gram', 0.5);
                  var rec = new SpeechRecognition();
                  var wkRec = new webkitSpeechRecognition();
                  rec.lang = 'en-US';
                  rec.continuous = true;
                  rec.interimResults = true;
                  rec.maxAlternatives = 2;
                  rec.grammars = gl;
                  window.__rec = rec;
                  window.__s2tEvents = [];
                  rec.onstart = function() { window.__s2tEvents.push('start'); };
                  rec.onaudiostart = function() { window.__s2tEvents.push('audiostart'); };
                  rec.onsoundstart = function() { window.__s2tEvents.push('soundstart'); };
                  rec.onspeechstart = function() { window.__s2tEvents.push('speechstart'); };
                  rec.onspeechend = function() { window.__s2tEvents.push('speechend'); };
                  rec.onsoundend = function() { window.__s2tEvents.push('soundend'); };
                  rec.onaudioend = function() { window.__s2tEvents.push('audioend'); };
                  rec.onend = function() { window.__s2tEvents.push('end'); };
                  rec.onerror = function(e) { window.__s2tEvents.push('error:' + e.error + ':' + (e instanceof SpeechRecognitionErrorEvent)); };
                  rec.addEventListener('result', function(e) {
                    var r0 = e.results[0];
                    var rItem = e.results.item(0);
                    window.__s2tEvents.push(
                      'result:' + (e instanceof SpeechRecognitionEvent) +
                      ':' + e.resultIndex +
                      ':' + e.results.length +
                      ':' + (r0 instanceof SpeechRecognitionResult) +
                      ':' + r0.isFinal +
                      ':' + r0[0].transcript +
                      ':' + rItem.item(0).transcript +
                      ':' + (r0[0] instanceof SpeechRecognitionAlternative) +
                      ':' + (e.results instanceof SpeechRecognitionResultList)
                    );
                  });
                  return [
                    rec instanceof EventTarget,
                    wkRec instanceof SpeechRecognition,
                    gl instanceof SpeechGrammarList,
                    gl.length,
                    gl[0] instanceof SpeechGrammar,
                    gl[0].weight,
                    gl.item(1).src
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(setupCheck).toEqual("true|true|true|2|true|0.8|https://s2t.test/commands.gram")

            runtime.evaluateJavaScript("window.__rec.start();")
            runtime.stepPeriodicTick(5f)

            expect(fakeProvider.startCalls.size).toEqual(1)
            val startCall = fakeProvider.startCalls.single()
            expect(startCall.config.lang).toEqual("en-US")
            expect(startCall.config.continuous).toBe(true)
            expect(startCall.config.interimResults).toBe(true)
            expect(startCall.config.maxAlternatives).toEqual(2)
            expect(startCall.config.grammars.size).toEqual(2)
            expect(startCall.config.grammars[0].weight).toEqual(0.8f)

            // Interim result then final result
            fakeProvider.emitResult(
                sessionId = startCall.sessionId,
                resultIndex = 0,
                results = listOf(
                    SpeechRecognitionResultItem(
                        isFinal = false,
                        alternatives = listOf(SpeechRecognitionAlternative("hel", 0.5f))
                    )
                )
            )
            fakeProvider.emitResult(
                sessionId = startCall.sessionId,
                resultIndex = 0,
                results = listOf(
                    SpeechRecognitionResultItem(
                        isFinal = true,
                        alternatives = listOf(
                            SpeechRecognitionAlternative("hello world", 0.95f),
                            SpeechRecognitionAlternative("halo world", 0.35f)
                        )
                    )
                )
            )
            runtime.stepPeriodicTick(5f)

            // stop() finishes cleanly and emits end
            runtime.evaluateJavaScript("window.__rec.stop();")
            runtime.stepPeriodicTick(5f)
            expect(fakeProvider.stopCalls).toEqual(listOf(startCall.sessionId))

            val eventsStr = runtime.evaluateJavaScript("window.__s2tEvents.join('|')").second
            expect(eventsStr).toEqual(
                "start|audiostart|soundstart|speechstart|" +
                    "result:true:0:1:true:false:hel:hel:true:true|" +
                    "result:true:0:1:true:true:hello world:hello world:true:true|" +
                    "speechend|soundend|audioend|end"
            )

            // abort() forwards to host provider and emits error('aborted') + end
            runtime.evaluateJavaScript("window.__s2tEvents = []; window.__rec.start();")
            runtime.stepPeriodicTick(5f)
            expect(fakeProvider.startCalls.size).toEqual(2)
            val secondSessionId = fakeProvider.startCalls[1].sessionId
            runtime.evaluateJavaScript("window.__rec.abort();")
            runtime.stepPeriodicTick(5f)
            expect(fakeProvider.abortCalls).toEqual(listOf(secondSessionId))
            val abortEvents = runtime.evaluateJavaScript("window.__s2tEvents.join('|')").second
            expect(abortEvents).toEqual("start|audiostart|soundstart|speechstart|error:aborted:true|end")

            // Unsupported backend fires SpeechRecognitionErrorEvent('service-not-allowed') + end
            fakeProvider.isSupported = false
            runtime.evaluateJavaScript("window.__s2tEvents = []; window.__rec.start();")
            runtime.stepPeriodicTick(5f)
            val unsupportedEvents = runtime.evaluateJavaScript("window.__s2tEvents.join('|')").second
            expect(unsupportedEvents).toEqual("error:service-not-allowed:true|end")

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
