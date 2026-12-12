package com.nexustools.genericui.ext.speech2text.webview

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
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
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

private class Wave11FakeS2tProvider : Speech2TextProvider {
    override val isSupported: Boolean = true
    override val backendId: String = "wave11-s2t"
    override val unavailableReason: String? = null

    val startCalls = ArrayList<Pair<String, SpeechRecognitionConfig>>()
    val stopCalls = ArrayList<String>()
    val abortCalls = ArrayList<String>()
    private val listeners = linkedMapOf<String, Speech2TextListener>()

    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
        startCalls.add(sessionId to config)
        listeners[sessionId] = listener
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
    }

    override fun stop(sessionId: String) {
        stopCalls.add(sessionId)
        listeners[sessionId]?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun abort(sessionId: String) {
        abortCalls.add(sessionId)
        listeners[sessionId]?.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(
                kind = SpeechRecognitionEventKind.ERROR,
                errorCode = SpeechRecognitionErrorCode.ABORTED,
                errorMessage = "Aborted"
            )
        )
        listeners[sessionId]?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    fun emitEvent(sessionId: String, event: SpeechRecognitionEvent) {
        listeners[sessionId]?.onSpeechRecognitionEvent(event)
    }
}

private fun createWave11S2tRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_SPEECH2TEXT to true
    ),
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
val wave11Speech2TextWebViewSuite: JestSuiteNode = jestSuite("Wave11Speech2TextWebViewTest") {

    beforeEach {
        Speech2TextExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)
        Speech2TextExtension.resetForTesting()
    }

    it("covers Speech2TextWebViewFeaturePlugin branch paths, duplicate start, bad grammar, cross-webview isolation, and event forwarding edge cases", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val fakeProvider = Wave11FakeS2tProvider()
        Speech2TextExtension.installProviderOverrideForTests(fakeProvider)
        Speech2TextWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)!!

        // hasPendingAsyncWork when runtime has no installed bridge, and onDocumentDisposed on unregistered engine
        val disabledRuntime = createWave11S2tRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SPEECH2TEXT to false),
            onHostPluginRequest = { _, _, _ -> null }
        )
        val extraEngine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 240,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            expect(plugin.hasPendingAsyncWork(disabledRuntime)).toBe(false)
            plugin.onDocumentDisposed(extraEngine)
        } finally {
            extraEngine.dispose()
            disabledRuntime.dispose()
        }

        val emittedEvents = ArrayList<Pair<String, BinaryValue?>>()
        val hostCtx1 = WebViewHostPluginContext(
            webViewId = "wv-s2t-11a",
            config = WebViewConfig(),
            workerEventEmitter = { _, eventName, payload ->
                emittedEvents.add(eventName to payload)
                true
            }
        )
        val hostCtx1Replacement = WebViewHostPluginContext(
            webViewId = "wv-s2t-11a",
            config = WebViewConfig(),
            workerEventEmitter = { _, eventName, payload ->
                emittedEvents.add(eventName to payload)
                true
            }
        )
        val hostCtxOther = WebViewHostPluginContext(
            webViewId = "wv-s2t-11b",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )

        // Attach hostCtx1 then replace with hostCtx1Replacement; detaching stale hostCtx1 leaves active context intact
        plugin.onHostSessionAttached(hostCtx1)
        plugin.onHostSessionAttached(hostCtx1Replacement)
        plugin.onHostSessionDetached(hostCtx1)

        try {
            // Blank recognitionId and empty payload on start/stop/abort
            val emptyStart = plugin.handleHostPluginRequest(
                Speech2TextWebViewFeaturePlugin.CMD_START,
                BinaryValue.ofObject(emptyMap()),
                hostCtx1Replacement
            )!!
            expect(emptyStart["ok"]?.asBoolean(true)).toBe(false)
            expect(emptyStart["error"]?.asString()).toEqual("aborted")

            val blankStart = plugin.handleHostPluginRequest(
                Speech2TextWebViewFeaturePlugin.CMD_START,
                BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("   "))),
                hostCtx1Replacement
            )!!
            expect(blankStart["ok"]?.asBoolean(true)).toBe(false)
            expect(blankStart["error"]?.asString()).toEqual("aborted")

            expect(
                plugin.handleHostPluginRequest(
                    Speech2TextWebViewFeaturePlugin.CMD_STOP,
                    BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("  "))),
                    hostCtx1Replacement
                )?.asBoolean(true)
            ).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    Speech2TextWebViewFeaturePlugin.CMD_ABORT,
                    BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("  "))),
                    hostCtx1Replacement
                )?.asBoolean(true)
            ).toBe(false)

            // Unknown recognitionId on stop/abort
            expect(
                plugin.handleHostPluginRequest(
                    Speech2TextWebViewFeaturePlugin.CMD_STOP,
                    BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("missing-rec"))),
                    hostCtx1Replacement
                )?.asBoolean(true)
            ).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    Speech2TextWebViewFeaturePlugin.CMD_ABORT,
                    BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("missing-rec"))),
                    hostCtx1Replacement
                )?.asBoolean(true)
            ).toBe(false)

            // Bad grammar weight (NaN) triggers Speech2TextException(BAD_GRAMMAR) during SpeechRecognitionConfig construction
            val badGrammarStart = plugin.handleHostPluginRequest(
                Speech2TextWebViewFeaturePlugin.CMD_START,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "recognitionId" to BinaryValue.ofString("rec-bad-gram"),
                        "grammars" to BinaryValue.ofArray(
                            listOf(
                                BinaryValue.ofObject(
                                    linkedMapOf(
                                        "src" to BinaryValue.ofString("bad.jsgf"),
                                        "weight" to BinaryValue.ofDouble(Double.NaN)
                                    )
                                )
                            )
                        )
                    )
                ),
                hostCtx1Replacement
            )!!
            expect(badGrammarStart["ok"]?.asBoolean(true)).toBe(false)
            expect(badGrammarStart["error"]?.asString()).toEqual("bad-grammar")

            // Non-array grammars + minimal payload defaults
            val minimalStart = plugin.handleHostPluginRequest(
                Speech2TextWebViewFeaturePlugin.CMD_START,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "recognitionId" to BinaryValue.ofString("rec-min"),
                        "grammars" to BinaryValue.ofString("not-an-array")
                    )
                ),
                hostCtx1Replacement
            )!!
            expect(minimalStart["ok"]?.asBoolean(false)).toBe(true)

            // Duplicate start with same recognitionId hits alreadyRunning -> invalid-state
            val dupStart = plugin.handleHostPluginRequest(
                Speech2TextWebViewFeaturePlugin.CMD_START,
                BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("rec-min"))),
                hostCtx1Replacement
            )!!
            expect(dupStart["ok"]?.asBoolean(true)).toBe(false)
            expect(dupStart["error"]?.asString()).toEqual("invalid-state")

            // Cross-webview isolation: hostCtxOther cannot stop or abort rec-min belonging to hostCtx1Replacement
            expect(
                plugin.handleHostPluginRequest(
                    Speech2TextWebViewFeaturePlugin.CMD_STOP,
                    BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("rec-min"))),
                    hostCtxOther
                )?.asBoolean(true)
            ).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    Speech2TextWebViewFeaturePlugin.CMD_ABORT,
                    BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("rec-min"))),
                    hostCtxOther
                )?.asBoolean(true)
            ).toBe(false)

            // Forward RESULT with non-null interpretation and ERROR with null errorCode + null errorMessage
            val sidMin = fakeProvider.startCalls.last().first
            fakeProvider.emitEvent(
                sidMin,
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.RESULT,
                    resultIndex = 0,
                    results = listOf(
                        SpeechRecognitionResultItem(
                            isFinal = true,
                            alternatives = listOf(SpeechRecognitionAlternative("open settings", 0.9f))
                        )
                    ),
                    interpretation = "intent:settings"
                )
            )
            fakeProvider.emitEvent(
                sidMin,
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = null,
                    errorMessage = null
                )
            )
            val resultPayload = emittedEvents.firstOrNull { it.second?.get("type")?.asString() == "result" }?.second
            expect(resultPayload?.get("interpretation")?.asString()).toEqual("intent:settings")
            val errPayload = emittedEvents.firstOrNull { it.second?.get("type")?.asString() == "error" }?.second
            expect(errPayload?.get("error")?.asString()).toEqual("service-not-allowed")
            expect(errPayload?.get("message")?.asString()).toEqual("")

            // Start second session with grammars array containing empty src, missing weight, and negative weight
            val gramStart = plugin.handleHostPluginRequest(
                Speech2TextWebViewFeaturePlugin.CMD_START,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "recognitionId" to BinaryValue.ofString("rec-gram"),
                        "grammars" to BinaryValue.ofArray(
                            listOf(
                                BinaryValue.ofObject(linkedMapOf("src" to BinaryValue.ofString(""))),
                                BinaryValue.ofObject(linkedMapOf("src" to BinaryValue.ofString("default-weight.jsgf"))),
                                BinaryValue.ofObject(
                                    linkedMapOf(
                                        "src" to BinaryValue.ofString("clamped.jsgf"),
                                        "weight" to BinaryValue.ofDouble(-2.5)
                                    )
                                )
                            )
                        )
                    )
                ),
                hostCtx1Replacement
            )!!
            expect(gramStart["ok"]?.asBoolean(false)).toBe(true)
            val lastCfg = fakeProvider.startCalls.last().second
            expect(lastCfg.grammars.size).toBe(2)
            expect(lastCfg.grammars[0].weight).toBe(1.0f)
            expect(lastCfg.grammars[1].weight).toBe(0.0f)

            expect(
                plugin.handleHostPluginRequest(
                    Speech2TextWebViewFeaturePlugin.CMD_STOP,
                    BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("rec-gram"))),
                    hostCtx1Replacement
                )?.asBoolean(false)
            ).toBe(true)
        } finally {
            plugin.onHostSessionDetached(hostCtx1Replacement)
            plugin.onHostSessionDetached(hostCtxOther)
        }
    }

    it("covers NjsSpeechRecognitionBridge getters/setters, grammar/event edge cases, .name, host errors, and document reset catch", timeoutMs = 15_000L) {
        Speech2TextWebViewExtension.register()
        var mode = "ok"
        var lastStartPayload: BinaryValue? = null
        val jsErrors = ArrayList<String>()

        val runtime = createWave11S2tRuntime(jsErrors = jsErrors) { _, command, payload ->
            when (command) {
                Speech2TextWebViewFeaturePlugin.CMD_START -> {
                    lastStartPayload = payload
                    when (mode) {
                        "null" -> null
                        "errBlank" -> BinaryValue.ofObject(
                            linkedMapOf(
                                "ok" to BinaryValue.ofBoolean(false),
                                "error" to BinaryValue.ofString(""),
                                "message" to BinaryValue.ofString("boom")
                            )
                        )
                        "invalidState" -> BinaryValue.ofObject(
                            linkedMapOf(
                                "ok" to BinaryValue.ofBoolean(false),
                                "error" to BinaryValue.ofString("invalid-state"),
                                "message" to BinaryValue.ofString("Host already started")
                            )
                        )
                        "invalidStateBlank" -> BinaryValue.ofObject(
                            linkedMapOf(
                                "ok" to BinaryValue.ofBoolean(false),
                                "error" to BinaryValue.ofString("invalid-state"),
                                "message" to BinaryValue.ofString("")
                            )
                        )
                        "throwStart" -> throw IllegalStateException("IPC down")
                        else -> BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                    }
                }
                Speech2TextWebViewFeaturePlugin.CMD_ABORT_ALL -> {
                    if (mode == "throwAbortAll") {
                        throw IllegalStateException("AbortAll failed")
                    }
                    BinaryValue.ofBoolean(true)
                }
                else -> BinaryValue.ofBoolean(true)
            }
        }

        try {
            runtime.loadHtml("<html><body></body></html>", "https://s2t-wave11.test/")

            val propsAndNames = runtime.evaluateJavaScript(
                """
                (function() {
                  var r = new SpeechRecognition();
                  var names = [
                    SpeechGrammar.name,
                    SpeechGrammarList.name,
                    SpeechRecognitionAlternative.name,
                    SpeechRecognitionResult.name,
                    SpeechRecognitionResultList.name,
                    SpeechRecognitionEvent.name,
                    SpeechRecognitionErrorEvent.name,
                    SpeechRecognition.name,
                    r.start.name
                  ].join('|');

                  var g = new SpeechGrammar();
                  g.src = null;
                  var srcAfterNull = g.src;
                  g.src = undefined;
                  Object.getOwnPropertyDescriptor(g, 'src').set.call(g);
                  g.weight = 0;
                  var wZero = g.weight;
                  g.weight = undefined;
                  g.weight = NaN;
                  g.weight = 'bad';
                  Object.getOwnPropertyDescriptor(g, 'weight').set.call(g);

                  var gl = new SpeechGrammarList();
                  gl.addFromString();
                  gl.addFromString(null, null);
                  gl.addFromString('cmd', NaN);
                  gl.addFromString('cmd2', -1);
                  gl.addFromString.call({});
                  gl.addFromURI();
                  gl.addFromURI(null, undefined);
                  gl.addFromURI('u1', NaN);
                  gl.addFromURI('u2', -2);
                  gl.addFromURI.call({});
                  var itemEdge = [
                    gl.item() === null,
                    gl.item(-1) === null,
                    gl.item(999) === null,
                    gl.item.call({}) === null,
                    gl.length
                  ].join(',');

                  var initGrammars = r.grammars instanceof SpeechGrammarList;
                  r.grammars = null;
                  r.grammars = 'ignored';
                  r.grammars = gl;
                  r.lang = null;
                  r.lang = undefined;
                  Object.getOwnPropertyDescriptor(r, 'lang').set.call(r);
                  r.continuous = true;
                  var contOn = r.continuous;
                  r.continuous = false;
                  Object.getOwnPropertyDescriptor(r, 'continuous').set.call(r);
                  r.interimResults = true;
                  var intOn = r.interimResults;
                  r.interimResults = false;
                  Object.getOwnPropertyDescriptor(r, 'interimResults').set.call(r);
                  r.maxAlternatives = 0;
                  var maZero = r.maxAlternatives;
                  Object.getOwnPropertyDescriptor(r, 'maxAlternatives').set.call(r);

                  var evDefault = new SpeechRecognitionEvent('result');
                  var evCustom = new SpeechRecognitionEvent('result', {
                    bubbles: true,
                    cancelable: true,
                    composed: true,
                    resultIndex: null,
                    results: null,
                    interpretation: null,
                    emma: 'emma-doc'
                  });
                  var evNullInit = new SpeechRecognitionEvent('soundstart', null);
                  evCustom.stopPropagation.call(1);
                  evCustom.stopImmediatePropagation.call(1);

                  var errDefault = new SpeechRecognitionErrorEvent('error');
                  var errCustom = new SpeechRecognitionErrorEvent('error', {
                    bubbles: true,
                    cancelable: true,
                    composed: true,
                    error: null,
                    message: undefined
                  });

                  return [
                    names,
                    srcAfterNull === '',
                    wZero,
                    g.weight,
                    itemEdge,
                    initGrammars,
                    r.grammars === gl,
                    contOn,
                    r.continuous,
                    intOn,
                    r.interimResults,
                    maZero,
                    evDefault.bubbles,
                    evDefault.resultIndex,
                    evDefault.results === null,
                    evDefault.emma === null,
                    evCustom.bubbles,
                    evCustom.cancelable,
                    evCustom.composed,
                    evCustom.emma,
                    evNullInit.type,
                    errDefault.error === '',
                    errCustom.bubbles,
                    errCustom.message === ''
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(propsAndNames).toEqual(
                "SpeechGrammar|SpeechGrammarList|SpeechRecognitionAlternative|SpeechRecognitionResult|" +
                    "SpeechRecognitionResultList|SpeechRecognitionEvent|SpeechRecognitionErrorEvent|" +
                    "SpeechRecognition|start|" +
                    "true|0|0|true,true,true,true,8|true|true|true|false|true|false|1|" +
                    "false|0|true|true|true|true|true|emma-doc|soundstart|true|true|true"
            )

            // Host invalid-state synchronous InvalidStateError (both with message and blank message)
            mode = "invalidState"
            val inv1 = runtime.evaluateJavaScript(
                """
                (function() {
                  var r = new SpeechRecognition();
                  try { r.start(); return 'no-err'; } catch (e) { return e.name + ':' + e.message; }
                })();
                """.trimIndent()
            ).second
            expect(inv1).toEqual("InvalidStateError:Host already started")

            mode = "invalidStateBlank"
            val inv2 = runtime.evaluateJavaScript(
                """
                (function() {
                  var r = new SpeechRecognition();
                  try { r.start(); return 'no-err'; } catch (e) { return e.name + ':' + e.message; }
                })();
                """.trimIndent()
            ).second
            expect(inv2).toEqual("InvalidStateError:SpeechRecognition has already started.")

            // Non-object and empty-field grammars + null reply / blank error / thrown start exception
            mode = "null"
            runtime.evaluateJavaScript(
                """
                window.__w11Errs = [];
                function runStartCase(tag) {
                  var r = new SpeechRecognition();
                  var gl = new SpeechGrammarList();
                  gl[0] = null;
                  gl[1] = {};
                  gl[2] = { src: null, weight: null };
                  r.grammars = gl;
                  r.onerror = function(e) { window.__w11Errs.push(tag + ':err:' + e.error + ':' + e.message); };
                  r.onend = function() { window.__w11Errs.push(tag + ':end'); };
                  r.start();
                }
                runStartCase('null');
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(lastStartPayload?.get("grammars")?.arrayElements?.size).toBe(2)

            mode = "errBlank"
            runtime.evaluateJavaScript("runStartCase('blank');")
            runtime.stepPeriodicTick(5f)

            mode = "throwStart"
            runtime.evaluateJavaScript("runStartCase('throw');")
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__w11Errs.join('|')").second).toEqual(
                "null:err:service-not-allowed:|null:end|" +
                    "blank:err:service-not-allowed:boom|blank:end|" +
                    "throw:err:service-not-allowed:IPC down|throw:end"
            )

            // Active session + malformed/edge host worker events (result/error/item edge cases)
            mode = "ok"
            runtime.evaluateJavaScript(
                """
                window.__w11Res = '';
                var rLive = new SpeechRecognition();
                window.__rLive = rLive;
                rLive.onresult = function(e) {
                  var r0 = e.results[0];
                  var r1 = e.results[1];
                  var listEdge = [
                    e.results.item() === null,
                    e.results.item(-1) === null,
                    e.results.item(50) === null,
                    e.results.item.call({}) === null
                  ].join(',');
                  var resEdge = [
                    r0.item() === null,
                    r0.item(-1) === null,
                    r0.item(50) === null,
                    r0.item.call({}) === null
                  ].join(',');
                  window.__w11Res = [
                    e.resultIndex,
                    e.interpretation,
                    e.emma === null,
                    r0.isFinal,
                    r0[0].transcript,
                    r0[0].confidence,
                    r0[1].confidence,
                    r1.isFinal,
                    r1.length,
                    listEdge,
                    resEdge
                  ].join('|');
                };
                rLive.onerror = function(e) {
                  window.__w11EvtErr = e.error + ':' + e.message;
                };
                rLive.start();
                """.trimIndent()
            )
            val liveRecId = lastStartPayload?.get("recognitionId")?.asString()!!

            // Ignored events: non-recognition event, null payload, missing/unknown recognitionId, blank type
            runtime.dispatchWorkerPluginEvent(Speech2TextWebViewFeaturePlugin.PLUGIN_ID, "otherEvent", null)
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                null
            )
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                BinaryValue.ofObject(emptyMap())
            )
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("  ")))
            )
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString("unknown-id")))
            )
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString(liveRecId)))
            )
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "recognitionId" to BinaryValue.ofString(liveRecId),
                        "type" to BinaryValue.ofString("")
                    )
                )
            )

            // Valid result with missing resultIndex, interpretation, missing fields & clamped confidences
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "recognitionId" to BinaryValue.ofString(liveRecId),
                        "type" to BinaryValue.ofString("result"),
                        "interpretation" to BinaryValue.ofString("interp-1"),
                        "results" to BinaryValue.ofArray(
                            listOf(
                                BinaryValue.ofObject(
                                    linkedMapOf(
                                        "alternatives" to BinaryValue.ofArray(
                                            listOf(
                                                BinaryValue.ofObject(linkedMapOf("confidence" to BinaryValue.ofDouble(2.5))),
                                                BinaryValue.ofObject(
                                                    linkedMapOf(
                                                        "transcript" to BinaryValue.ofString("low"),
                                                        "confidence" to BinaryValue.ofDouble(-0.5)
                                                    )
                                                )
                                            )
                                        )
                                    )
                                ),
                                BinaryValue.ofObject(emptyMap())
                            )
                        )
                    )
                )
            )
            // Error event with blank error and missing message
            runtime.dispatchWorkerPluginEvent(
                Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "recognitionId" to BinaryValue.ofString(liveRecId),
                        "type" to BinaryValue.ofString("error"),
                        "error" to BinaryValue.ofString("")
                    )
                )
            )
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__w11Res").second).toEqual(
                "0|interp-1|true|false||1|0|false|0|true,true,true,true|true,true,true,true"
            )
            expect(runtime.evaluateJavaScript("window.__w11EvtErr").second).toEqual("service-not-allowed:")

            // Navigating when CMD_ABORT_ALL throws is safely caught in resetForNewDocument()
            mode = "throwAbortAll"
            runtime.loadHtml("<html><body>after</body></html>", "https://s2t-wave11.test/after")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
