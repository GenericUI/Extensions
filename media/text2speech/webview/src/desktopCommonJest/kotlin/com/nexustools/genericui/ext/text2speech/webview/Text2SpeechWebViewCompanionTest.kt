package com.nexustools.genericui.ext.text2speech.webview

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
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

private class FakeText2SpeechWebViewDriver(
    var supported: Boolean = true
) : Text2SpeechDriver {
    data class SpokenCall(val utteranceId: String, val text: String, val options: SpeechOptions)

    private var listener: Text2SpeechListener? = null
    override var status: SpeechStatus = SpeechStatus.IDLE
    override var isDisposed: Boolean = false
    val spoken = ArrayList<SpokenCall>()
    var stopCount: Int = 0
    var pauseCount: Int = 0
    var resumeCount: Int = 0

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = supported,
            backendId = "test-tts",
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
        spoken.add(SpokenCall(utteranceId, text, options))
        status = SpeechStatus.SPEAKING
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.STARTED,
                utteranceId = utteranceId,
                text = text,
                status = SpeechStatus.SPEAKING
            )
        )
    }

    fun emitCompleted(utteranceId: String) {
        status = SpeechStatus.IDLE
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.COMPLETED,
                utteranceId = utteranceId,
                status = SpeechStatus.IDLE
            )
        )
    }

    override fun cancelUtterance(utteranceId: String) {
        status = SpeechStatus.IDLE
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.CANCELLED,
                utteranceId = utteranceId,
                status = SpeechStatus.IDLE
            )
        )
    }

    override fun pause() {
        pauseCount++
        status = SpeechStatus.PAUSED
        val lastId = spoken.lastOrNull()?.utteranceId
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.PAUSED,
                utteranceId = lastId,
                status = SpeechStatus.PAUSED
            )
        )
    }

    override fun resume() {
        resumeCount++
        status = SpeechStatus.SPEAKING
        val lastId = spoken.lastOrNull()?.utteranceId
        listener?.onText2SpeechEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.RESUMED,
                utteranceId = lastId,
                status = SpeechStatus.SPEAKING
            )
        )
    }

    override fun stop() {
        stopCount++
        status = SpeechStatus.IDLE
    }

    override fun listVoices(): List<SpeechVoice> = listOf(
        SpeechVoice(id = "voice-en", name = "Generic English", languageTag = "en-US", isDefault = true),
        SpeechVoice(id = "voice-fr", name = "Generic French", languageTag = "fr-FR", isNetworkRequired = true)
    )

    override fun defaultVoice(): SpeechVoice = listVoices().first()

    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings(
        defaultVoiceId = "voice-en",
        defaultLanguageTag = "en-US"
    )

    override fun dispose() {
        isDisposed = true
        listener = null
    }
}

private fun createTtsTestRuntime(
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
val text2SpeechWebViewCompanionSuite: JestSuiteNode = jestSuite("Text2SpeechWebViewCompanionTest") {

    beforeEach {
        Text2SpeechRegistry.resetAll()
        WebViewFeaturePluginRegistry.unregister(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)
        Text2SpeechRegistry.resetAll()
    }

    it("gates window.speechSynthesis APIs when capabilities.text2Speech is false", timeoutMs = 15_000L) {
        Text2SpeechWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createTtsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_TEXT_TO_SPEECH to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                "typeof window.speechSynthesis + '|' + typeof SpeechSynthesisUtterance + '|' + typeof SpeechSynthesisVoice"
            ).second
            expect(res).toEqual("undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges speechSynthesis, SpeechSynthesisUtterance, SpeechSynthesisVoice, pause/resume/cancel, and events to Text2Speech", timeoutMs = 15_000L) {
        val fakeDriver = FakeText2SpeechWebViewDriver(supported = true)
        Text2SpeechRegistry.registerDriverFactory { { fakeDriver } }
        Text2SpeechWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID)
            ?: throw AssertionError("Expected Text2SpeechWebViewFeaturePlugin registered")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-tts-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createTtsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_TEXT_TO_SPEECH to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml("<html><body></body></html>", "https://tts.test/")
            val voicesCheck = runtime.evaluateJavaScript(
                """
                (function() {
                  var voices = window.speechSynthesis.getVoices();
                  return [
                    voices.length,
                    voices[0] instanceof SpeechSynthesisVoice,
                    voices[0].voiceURI,
                    voices[0].name,
                    voices[0].lang,
                    voices[0].localService,
                    voices[0].default,
                    voices[1].localService,
                    speechSynthesis.speaking,
                    speechSynthesis.paused
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(voicesCheck).toEqual("2|true|voice-en|Generic English|en-US|true|true|false|false|false")

            runtime.evaluateJavaScript(
                """
                window.__ttsEvents = [];
                var voices = speechSynthesis.getVoices();
                window.__utt = new SpeechSynthesisUtterance('Hello GenericUI');
                window.__utt.lang = 'en-US';
                window.__utt.voice = voices[0];
                window.__utt.rate = 1.25;
                window.__utt.pitch = 1.1;
                window.__utt.volume = 0.8;
                window.__utt.onstart = function(e) { window.__ttsEvents.push('start:' + (e instanceof SpeechSynthesisEvent)); };
                window.__utt.onpause = function() { window.__ttsEvents.push('pause'); };
                window.__utt.onresume = function() { window.__ttsEvents.push('resume'); };
                window.__utt.addEventListener('end', function() { window.__ttsEvents.push('end'); });
                window.__utt.onerror = function(e) { window.__ttsEvents.push('error:' + e.error); };
                speechSynthesis.speak(window.__utt);
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)

            expect(fakeDriver.spoken.size).toEqual(1)
            val call = fakeDriver.spoken.single()
            expect(call.text).toEqual("Hello GenericUI")
            expect(call.options.voiceId).toEqual("voice-en")
            expect(call.options.languageTag).toEqual("en-US")
            expect(call.options.rate).toEqual(1.25f)
            expect(call.options.pitch).toEqual(1.1f)
            expect(call.options.volume).toEqual(0.8f)

            expect(runtime.evaluateJavaScript("speechSynthesis.speaking + '|' + speechSynthesis.paused").second)
                .toEqual("true|false")

            runtime.evaluateJavaScript("speechSynthesis.pause();")
            runtime.stepPeriodicTick(5f)
            expect(fakeDriver.pauseCount).toEqual(1)
            expect(runtime.evaluateJavaScript("speechSynthesis.paused").second).toEqual("true")

            runtime.evaluateJavaScript("speechSynthesis.resume();")
            runtime.stepPeriodicTick(5f)
            expect(fakeDriver.resumeCount).toEqual(1)
            expect(runtime.evaluateJavaScript("speechSynthesis.paused").second).toEqual("false")

            fakeDriver.emitCompleted(call.utteranceId)
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__ttsEvents.join(',')").second)
                .toEqual("start:true,pause,resume,end")
            expect(runtime.evaluateJavaScript("speechSynthesis.speaking").second).toEqual("false")

            // Unsupported backend fires SpeechSynthesisErrorEvent honestly
            fakeDriver.supported = false
            runtime.evaluateJavaScript(
                """
                var u2 = new SpeechSynthesisUtterance('Blocked');
                u2.onerror = function(e) { window.__ttsEvents.push('err2:' + e.error); };
                speechSynthesis.speak(u2);
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__ttsEvents.indexOf('err2:synthesis-unavailable') >= 0").second)
                .toEqual("true")

            // Cancel forwards to Text2Speech.stop()
            fakeDriver.supported = true
            runtime.evaluateJavaScript("speechSynthesis.cancel();")
            expect(fakeDriver.stopCount).toEqual(1)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
