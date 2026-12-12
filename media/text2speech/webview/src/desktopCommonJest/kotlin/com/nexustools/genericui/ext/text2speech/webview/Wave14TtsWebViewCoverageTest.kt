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

private class Wave14FakeTtsDriver(
    var supported: Boolean = true,
    var throwOnOps: Boolean = false
) : Text2SpeechDriver {
    private var listener: Text2SpeechListener? = null
    override var status: SpeechStatus = SpeechStatus.IDLE
    override var isDisposed: Boolean = false
    val spokenIds = mutableListOf<String>()

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = supported,
            backendId = "wave14-tts",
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
        if (throwOnOps) throw IllegalStateException("speak failed")
        spokenIds.add(utteranceId)
        status = SpeechStatus.SPEAKING
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(Text2SpeechEventType.STARTED, utteranceId = utteranceId, text = text, status = SpeechStatus.SPEAKING)
        )
    }

    fun emitPaused(id: String) {
        status = SpeechStatus.PAUSED
        listener?.onText2SpeechEvent(Text2SpeechEvent(Text2SpeechEventType.PAUSED, utteranceId = id, status = SpeechStatus.PAUSED))
    }

    fun emitResumed(id: String) {
        status = SpeechStatus.SPEAKING
        listener?.onText2SpeechEvent(Text2SpeechEvent(Text2SpeechEventType.RESUMED, utteranceId = id, status = SpeechStatus.SPEAKING))
    }

    fun emitCompleted(id: String) {
        status = SpeechStatus.IDLE
        listener?.onText2SpeechEvent(Text2SpeechEvent(Text2SpeechEventType.COMPLETED, utteranceId = id, status = SpeechStatus.IDLE))
    }

    fun emitCancelled(id: String) {
        status = SpeechStatus.IDLE
        listener?.onText2SpeechEvent(Text2SpeechEvent(Text2SpeechEventType.CANCELLED, utteranceId = id, status = SpeechStatus.IDLE))
    }

    fun emitError(id: String, code: Text2SpeechErrorCode?) {
        status = SpeechStatus.ERROR
        listener?.onText2SpeechEvent(Text2SpeechEvent(Text2SpeechEventType.ERROR, utteranceId = id, errorCode = code, errorMessage = "err", status = SpeechStatus.ERROR))
    }

    override fun cancelUtterance(utteranceId: String) {
        status = SpeechStatus.IDLE
    }

    override fun pause() {
        if (throwOnOps) throw IllegalStateException("pause failed")
        status = SpeechStatus.PAUSED
    }

    override fun resume() {
        if (throwOnOps) throw IllegalStateException("resume failed")
        status = SpeechStatus.SPEAKING
    }

    override fun stop() {
        if (throwOnOps) throw IllegalStateException("stop failed")
        status = SpeechStatus.IDLE
    }

    override fun listVoices(): List<SpeechVoice> {
        if (throwOnOps) throw IllegalStateException("listVoices failed")
        return listOf(SpeechVoice(id = "v14", name = "Voice 14", languageTag = "en-US", isDefault = true))
    }

    override fun defaultVoice(): SpeechVoice = SpeechVoice(id = "v14", name = "Voice 14", languageTag = "en-US", isDefault = true)
    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings("v14", "en-US")
    override fun dispose() {
        isDisposed = true
        listener = null
    }
}

@JestSuite
val wave14TtsWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave14TtsWebViewCoverageTest") {

    beforeEach {
        Text2SpeechRegistry.resetAll()
        WebViewFeaturePluginRegistry.unregister(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)
        Text2SpeechRegistry.resetAll()
    }

    it("covers Text2SpeechWebViewFeaturePlugin lifecycle/error mapping and NjsSpeechSynthesisBridge voices, pause/resume/cancel, and host exceptions", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val fakeDriver = Wave14FakeTtsDriver(supported = false)
        Text2SpeechRegistry.registerDriverFactory { { fakeDriver } }
        Text2SpeechWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)!!
        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-14-tts",
            config = WebViewConfig(),
            workerEventEmitter = { pId, eName, payload ->
                runtime.dispatchWorkerPluginEvent(pId, eName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        // Unsupported CMD_STATE and CMD_SPEAK
        val unsupState = plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_STATE, null, hostCtx)
        expect(unsupState?.get("speaking")?.asBoolean(true)).toBe(false)
        val unsupSpeak = plugin.handleHostPluginRequest(
            Text2SpeechWebViewFeaturePlugin.CMD_SPEAK,
            BinaryValue.ofObject(linkedMapOf("utteranceId" to BinaryValue.ofString("u-unsup"), "text" to BinaryValue.ofString("hi"))),
            hostCtx
        )
        expect(unsupSpeak?.get("error")?.asString()).toEqual("synthesis-unavailable")

        fakeDriver.supported = true

        // Invalid SpeechOptions -> invalid-argument
        val badOptsSpeak = plugin.handleHostPluginRequest(
            Text2SpeechWebViewFeaturePlugin.CMD_SPEAK,
            BinaryValue.ofObject(
                linkedMapOf(
                    "utteranceId" to BinaryValue.ofString("u-bad"),
                    "text" to BinaryValue.ofString("hi"),
                    "rate" to BinaryValue.ofDouble(-1.0)
                )
            ),
            hostCtx
        )
        expect(badOptsSpeak?.get("error")?.asString()).toEqual("invalid-argument")

        var throwFromHostBridge = false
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
                if (throwFromHostBridge) throw RuntimeException("host IPC failed")
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )

        try {
            runtime.loadHtml("<html><body></body></html>", "https://tts-w14.test/")
            val checks = runtime.evaluateJavaScript(
                """
                (function() {
                  var voices = speechSynthesis.getVoices();
                  var v = voices[0];
                  var uEmpty = new SpeechSynthesisUtterance();
                  uEmpty.text = 'Hello W14';
                  uEmpty.lang = 'en-US';
                  uEmpty.voice = v;
                  uEmpty.pitch = 1.25;
                  uEmpty.rate = 1.1;
                  uEmpty.volume = 0.8;

                  var se = new SpeechSynthesisEvent('end');
                  var see = new SpeechSynthesisErrorEvent('error');

                  window.__w14t = [];
                  uEmpty.onstart = function() { window.__w14t.push('start'); };
                  uEmpty.onpause = function() { window.__w14t.push('pause'); };
                  uEmpty.onresume = function() { window.__w14t.push('resume'); };
                  uEmpty.onend = function() { window.__w14t.push('end'); };
                  uEmpty.onerror = function(e) { window.__w14t.push('err:' + e.error); };

                  speechSynthesis.speak(uEmpty);
                  speechSynthesis.pause();
                  var isPaused = speechSynthesis.paused;
                  speechSynthesis.resume();

                  return [
                    voices.length,
                    v.voiceURI,
                    v.name,
                    v.lang,
                    v.localService,
                    v.default,
                    se.type,
                    see.error,
                    isPaused
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(checks).toEqual("1|v14|Voice 14|en-US|true|true|end|synthesis-failed|true")

            val firstId = fakeDriver.spokenIds.first()
            fakeDriver.emitPaused(firstId)
            fakeDriver.emitResumed(firstId)
            fakeDriver.emitCompleted(firstId)
            runtime.stepPeriodicTick(10f)
            expect(runtime.evaluateJavaScript("window.__w14t.join(',')").second).toEqual("start,pause,resume,end")

            // Exercise all remaining error code mappings + CANCELLED
            val codes = listOf(
                Text2SpeechErrorCode.UNSUPPORTED,
                Text2SpeechErrorCode.NOT_INITIALIZED,
                Text2SpeechErrorCode.INVALID_OPTIONS,
                Text2SpeechErrorCode.CANCELLED,
                Text2SpeechErrorCode.ENGINE_FAILURE,
                Text2SpeechErrorCode.DISPOSED,
                null
            )
            for (c in codes) {
                runtime.evaluateJavaScript(
                    """
                    var uc = new SpeechSynthesisUtterance('ErrTest');
                    uc.onerror = function(e) { window.__w14t.push(e.error); };
                    speechSynthesis.speak(uc);
                    """.trimIndent()
                )
                val id = fakeDriver.spokenIds.last()
                fakeDriver.emitError(id, c)
                runtime.stepPeriodicTick(10f)
            }
            expect(runtime.evaluateJavaScript("window.__w14t.join(',')").second)
                .toContain("synthesis-unavailable,synthesis-unavailable,invalid-argument,canceled,synthesis-failed,synthesis-failed,synthesis-failed")

            // Cancel utterance flow
            runtime.evaluateJavaScript("var uCancel = new SpeechSynthesisUtterance('CancelMe'); speechSynthesis.speak(uCancel);")
            val cancelId = fakeDriver.spokenIds.last()
            fakeDriver.emitCancelled(cancelId)
            runtime.evaluateJavaScript("speechSynthesis.cancel();")
            runtime.stepPeriodicTick(10f)

            // Driver throwing exceptions on pause, resume, listVoices, stop
            fakeDriver.throwOnOps = true
            expect(plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_VOICES, null, hostCtx)?.arrayElements?.size).toEqual(0)
            expect(plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_PAUSE, null, hostCtx)?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_RESUME, null, hostCtx)?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(Text2SpeechWebViewFeaturePlugin.CMD_CANCEL, null, hostCtx)?.asBoolean(false)).toBe(true)

            // Host bridge throwing inside NjsSpeechSynthesisBridge
            throwFromHostBridge = true
            runtime.evaluateJavaScript(
                """
                window.__w14BridgeErr = '';
                var uFail = new SpeechSynthesisUtterance('BridgeFail');
                uFail.onerror = function(e) { window.__w14BridgeErr = e.error; };
                speechSynthesis.speak(uFail);
                var s = speechSynthesis.speaking;
                var vs = speechSynthesis.getVoices();
                """.trimIndent()
            )
            runtime.stepPeriodicTick(10f)
            expect(runtime.evaluateJavaScript("window.__w14BridgeErr").second).toEqual("synthesis-failed")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            fakeDriver.throwOnOps = false
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
