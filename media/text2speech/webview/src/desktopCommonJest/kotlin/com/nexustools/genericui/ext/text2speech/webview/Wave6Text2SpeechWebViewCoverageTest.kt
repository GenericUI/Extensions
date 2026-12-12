package com.nexustools.genericui.ext.text2speech.webview

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver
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

private class Wave6FakeTtsDriver(
    var supported: Boolean = true,
    var throwOnSpeak: Boolean = false
) : Text2SpeechDriver {
    private var listener: Text2SpeechListener? = null
    override var status: SpeechStatus = SpeechStatus.IDLE
    override var isDisposed: Boolean = false
    var lastId: String? = null
    val spokenIds = mutableListOf<String>()
    var stopCount: Int = 0

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = supported,
            backendId = "wave6-tts",
            supportsVoiceSelection = true,
            supportsLanguageSelection = true,
            supportsRate = true,
            supportsPitch = true,
            supportsVolume = true,
            supportsPauseResume = true
        )

    override fun setListener(listener: Text2SpeechListener?) {
        this.listener = listener
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        if (throwOnSpeak) throw IllegalStateException("TTS speak failure")
        lastId = utteranceId
        spokenIds.add(utteranceId)
        status = SpeechStatus.SPEAKING
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(Text2SpeechEventType.STARTED, utteranceId = utteranceId, text = text, status = SpeechStatus.SPEAKING)
        )
    }

    fun emitBoundary(utteranceId: String, charIndex: Int, charLength: Int) {
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.BOUNDARY,
                utteranceId = utteranceId,
                charIndex = charIndex,
                charLength = charLength,
                status = SpeechStatus.SPEAKING
            )
        )
    }

    fun emitError(utteranceId: String, code: Text2SpeechErrorCode?, message: String?) {
        status = SpeechStatus.ERROR
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.ERROR,
                utteranceId = utteranceId,
                errorCode = code,
                errorMessage = message,
                status = SpeechStatus.ERROR
            )
        )
    }

    fun emitStatusChanged(utteranceId: String) {
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(Text2SpeechEventType.STATUS_CHANGED, utteranceId = utteranceId, status = status)
        )
    }

    override fun cancelUtterance(utteranceId: String) {
        status = SpeechStatus.IDLE
    }

    override fun pause() {
        status = SpeechStatus.PAUSED
    }

    override fun resume() {
        status = SpeechStatus.SPEAKING
    }

    override fun stop() {
        stopCount++
        status = SpeechStatus.IDLE
    }

    override fun listVoices(): List<SpeechVoice> = listOf(
        SpeechVoice(id = "v1", name = "Voice 1", languageTag = "en-US", isDefault = true)
    )

    override fun defaultVoice(): SpeechVoice = listVoices().first()
    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings("v1", "en-US")
    override fun dispose() {
        isDisposed = true
        listener = null
    }
}

@JestSuite
val wave6Text2SpeechWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave6Text2SpeechWebViewCoverageTest") {

    beforeEach {
        Text2SpeechRegistry.resetAll()
        WebViewFeaturePluginRegistry.unregister(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)
        Text2SpeechRegistry.resetAll()
    }

    it("covers illegal constructors, utterance setters, boundary/error mapping, unsupported state/pause/resume, and detach stop", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val fakeDriver = Wave6FakeTtsDriver(supported = false)
        Text2SpeechRegistry.registerDriverFactory { { fakeDriver } }
        Text2SpeechWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)!!
        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-tts-wave6",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        // Unsupported IPC edge cases
        expect(plugin.handleHostPluginRequest("unknown", null, hostCtx)).toBeNull()
        expect(plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_VOICES, null, hostCtx)?.arrayElements?.size).toEqual(0)
        expect(plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_PAUSE, null, hostCtx)?.asBoolean(true)).toBe(false)
        expect(plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_RESUME, null, hostCtx)?.asBoolean(true)).toBe(false)
        val missingIdReply = plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_SPEAK, null, hostCtx)
        expect(missingIdReply?.get("error")?.asString()).toEqual("invalid-argument")

        fakeDriver.supported = true

        val jsErrors = ArrayList<String>()
        runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_TEXT_TO_SPEECH to true),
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
            runtime.loadHtml("<html><body></body></html>", "https://tts-wave6.test/")
            val apiChecks = runtime.evaluateJavaScript(
                """
                (function() {
                  var u = new SpeechSynthesisUtterance('Hello');
                  u.text = 'World';
                  u.lang = 'en-GB';
                  u.volume = 2.5;
                  u.rate = 0.01;
                  u.pitch = 0.0;
                  u.voice = null;

                  var se = new SpeechSynthesisEvent('start', { utterance: u, charIndex: 1, charLength: 3, elapsedTime: 0.25, name: 'w' });
                  se.preventDefault();
                  se.stopPropagation();
                  se.stopImmediatePropagation();
                  var see = new SpeechSynthesisErrorEvent('error', { utterance: u, error: 'canceled' });

                  var errs = 0;
                  var bad = [
                    function() { SpeechSynthesisVoice(); },
                    function() { new SpeechSynthesisVoice(); },
                    function() { SpeechSynthesis(); },
                    function() { new SpeechSynthesis(); },
                    function() { SpeechSynthesisEvent(); },
                    function() { SpeechSynthesisErrorEvent(); },
                    function() { SpeechSynthesisUtterance(); },
                    function() { speechSynthesis.speak('not-an-utterance'); }
                  ];
                  for (var i = 0; i < bad.length; i++) {
                    try { bad[i](); } catch (e) { errs++; }
                  }

                  return [
                    u.text,
                    u.lang,
                    u.volume,
                    u.rate,
                    u.pitch,
                    u.voice === null,
                    se.charIndex,
                    se.name,
                    see.error,
                    errs
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(apiChecks).toEqual("World|en-GB|1|0.1|0|true|1|w|canceled|8")

            // Speak two utterances to test pending == true, boundary, status_changed, and error code mappings
            runtime.evaluateJavaScript(
                """
                window.__evts = [];
                var u1 = new SpeechSynthesisUtterance('First');
                var u2 = new SpeechSynthesisUtterance('Second');
                u1.onboundary = function(e) {
                  e.preventDefault();
                  e.stopPropagation();
                  e.stopImmediatePropagation();
                  window.__evts.push('boundary:' + e.charIndex + ':' + e.charLength);
                };
                u1.onerror = function(e) {
                  window.__evts.push('error:' + e.error);
                };
                speechSynthesis.speak(u1);
                speechSynthesis.speak(u2);
                """.trimIndent()
            )
            expect(runtime.evaluateJavaScript("speechSynthesis.pending + '|' + speechSynthesis.speaking").second).toEqual("true|true")

            val firstEngineId = fakeDriver.spokenIds.first()
            fakeDriver.emitStatusChanged(firstEngineId)
            fakeDriver.emitBoundary(firstEngineId, 2, 4)
            fakeDriver.emitError(firstEngineId, Text2SpeechErrorCode.VOICE_NOT_FOUND, "missing")
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__evts.join('|')").second).toEqual("boundary:2:4|error:voice-unavailable")

            // Detaching while second utterance is still queued triggers Text2Speech.stop()
            plugin.onHostSessionDetached(hostCtx)
            expect(fakeDriver.stopCount >= 1).toBe(true)

            // Reattach and test throwOnSpeak -> error event in worker
            plugin.onHostSessionAttached(hostCtx)
            fakeDriver.throwOnSpeak = true
            runtime.evaluateJavaScript(
                """
                window.__failErr = '';
                var u3 = new SpeechSynthesisUtterance('Fail');
                u3.onerror = function(e) { window.__failErr = e.error; };
                speechSynthesis.speak(u3);
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__failErr").second).toEqual("synthesis-failed")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
