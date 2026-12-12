package com.nexustools.genericui.ext.speech2text.webview

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextExtension
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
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

private class Wave6FakeS2tProvider(
    var throwOnStart: Boolean = false
) : Speech2TextProvider {
    override val isSupported: Boolean = true
    override val backendId: String = "wave6-s2t"
    override val unavailableReason: String? = null

    val startedIds = mutableListOf<String>()
    val abortedIds = mutableListOf<String>()
    private val listeners = linkedMapOf<String, Speech2TextListener>()

    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
        if (throwOnStart) {
            throw IllegalStateException("Mic hardware fault")
        }
        startedIds.add(sessionId)
        listeners[sessionId] = listener
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
    }

    override fun stop(sessionId: String) {
        listeners[sessionId]?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun abort(sessionId: String) {
        abortedIds.add(sessionId)
        listeners[sessionId]?.let {
            Speech2TextEventSupport.emitErrorAndEnd(it, SpeechRecognitionErrorCode.ABORTED, "Aborted")
        }
    }

    fun emitNoMatch(sessionId: String) {
        listeners[sessionId]?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH))
    }
}

@JestSuite
val wave6Speech2TextWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave6Speech2TextWebViewCoverageTest") {

    beforeEach {
        Speech2TextExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)
        Speech2TextExtension.resetForTesting()
    }

    it("covers SpeechGrammar, event constructors, duplicate start error, nomatch, navigation abort, and host IPC edge cases", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val fakeProvider = Wave6FakeS2tProvider()
        Speech2TextExtension.installProviderOverrideForTests(fakeProvider)
        Speech2TextWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(Speech2TextWebViewFeaturePlugin.PLUGIN_ID)!!
        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-s2t-wave6",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        // Direct host IPC edge cases: unknown command, missing recognitionId
        expect(plugin.handleHostPluginRequest("unknown", null, hostCtx)).toBeNull()
        val missingStart = plugin.handleHostPluginRequest(Speech2TextWebViewFeaturePlugin.CMD_START, null, hostCtx)
        expect(missingStart?.get("ok")?.asBoolean(true)).toBe(false)
        expect(plugin.handleHostPluginRequest(Speech2TextWebViewFeaturePlugin.CMD_STOP, null, hostCtx)?.asBoolean(true)).toBe(false)
        expect(plugin.handleHostPluginRequest(Speech2TextWebViewFeaturePlugin.CMD_ABORT, null, hostCtx)?.asBoolean(true)).toBe(false)

        val jsErrors = ArrayList<String>()
        runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SPEECH2TEXT to true),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml("<html><body></body></html>", "https://s2t-wave6.test/")
            val ctorChecks = runtime.evaluateJavaScript(
                """
                (function() {
                  var g = new SpeechGrammar();
                  g.src = 'https://s2t.test/g.jsgf';
                  g.weight = 0.75;
                  g.weight = -5;
                  var gl = new SpeechGrammarList();
                  var itemNull = gl.item(5) === null;

                  var re = new SpeechRecognitionEvent('result', { resultIndex: 2, interpretation: 'ok' });
                  var ee = new SpeechRecognitionErrorEvent('error', { error: 'no-speech', message: 'silent' });
                  re.preventDefault();
                  re.stopPropagation();
                  re.stopImmediatePropagation();

                  var errs = 0;
                  var checks = [
                    function() { SpeechGrammar(); },
                    function() { SpeechGrammarList(); },
                    function() { SpeechRecognitionAlternative(); },
                    function() { new SpeechRecognitionAlternative(); },
                    function() { SpeechRecognitionEvent(); },
                    function() { new SpeechRecognitionEvent(); },
                    function() { SpeechRecognitionErrorEvent(); },
                    function() { new SpeechRecognitionErrorEvent(); },
                    function() { SpeechRecognition(); }
                  ];
                  for (var i = 0; i < checks.length; i++) {
                    try { checks[i](); } catch (e) { errs++; }
                  }

                  return [
                    g instanceof SpeechGrammar,
                    g.src,
                    g.weight,
                    itemNull,
                    re.resultIndex,
                    re.interpretation,
                    ee.error,
                    ee.message,
                    errs
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(ctorChecks).toEqual("true|https://s2t.test/g.jsgf|0.75|true|2|ok|no-speech|silent|9")

            // Start active session, test stop/abort no-ops before start and InvalidStateError on double start
            val dupStart = runtime.evaluateJavaScript(
                """
                (function() {
                  var r = new SpeechRecognition();
                  window.__r = r;
                  window.__nm = 0;
                  r.onnomatch = function(e) { window.__nm++; };
                  r.stop();
                  r.abort();
                  r.lang = 'en-US';
                  r.maxAlternatives = 3;
                  r.start();
                  var dupErr = false;
                  try { r.start(); } catch (e) { dupErr = true; }
                  return [r.lang, r.maxAlternatives, dupErr].join('|');
                })();
                """.trimIndent()
            ).second
            expect(dupStart).toEqual("en-US|3|true")
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)

            // Emit nomatch while active
            val sid = fakeProvider.startedIds.single()
            fakeProvider.emitNoMatch(sid)
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__nm").second).toEqual("1")

            // Navigating to a new page invokes onDocumentDisposed -> resetForNewDocument -> CMD_ABORT_ALL
            runtime.loadHtml("<html><body>next</body></html>", "https://s2t-wave6.test/next")
            expect(fakeProvider.abortedIds).toEqual(listOf(sid))
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            // Provider throwing in start() returns errorReply -> emits error + end
            fakeProvider.throwOnStart = true
            runtime.evaluateJavaScript(
                """
                window.__err = '';
                var r2 = new SpeechRecognition();
                r2.onerror = function(e) { window.__err = e.error; };
                r2.start();
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__err").second).toEqual("service-not-allowed")

            // Active host session cleanup on detach
            fakeProvider.throwOnStart = false
            runtime.evaluateJavaScript("var r3 = new SpeechRecognition(); r3.start();")
            plugin.onHostSessionDetached(hostCtx)
            expect(fakeProvider.abortedIds.size).toEqual(2)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
