package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private fun createWave6AudioTracksRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    MediaWebViewExtension.register()
    MediaWebViewFeaturePlugin.registerAlienExtensions()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun buildWave6WavDataUrl(sampleRateHz: Int = 8000): String {
    val sampleCount = 400
    val dataSize = sampleCount * 2
    val bytes = ByteArray(44 + dataSize)
    fun putAscii(off: Int, text: String) {
        for (i in text.indices) bytes[off + i] = text[i].code.toByte()
    }
    fun putIntLE(off: Int, value: Int) {
        bytes[off] = (value and 0xFF).toByte()
        bytes[off + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[off + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[off + 3] = ((value ushr 24) and 0xFF).toByte()
    }
    fun putShortLE(off: Int, value: Int) {
        bytes[off] = (value and 0xFF).toByte()
        bytes[off + 1] = ((value ushr 8) and 0xFF).toByte()
    }
    putAscii(0, "RIFF")
    putIntLE(4, 36 + dataSize)
    putAscii(8, "WAVE")
    putAscii(12, "fmt ")
    putIntLE(16, 16)
    putShortLE(20, 1)
    putShortLE(22, 1)
    putIntLE(24, sampleRateHz)
    putIntLE(28, sampleRateHz * 2)
    putShortLE(32, 2)
    putShortLE(34, 16)
    putAscii(36, "data")
    putIntLE(40, dataSize)
    for (i in 0 until sampleCount) {
        val sample = (sin(2.0 * PI * 440.0 * i / sampleRateHz.toDouble()) * 16000.0).roundToInt()
        putShortLE(44 + i * 2, sample)
    }
    return DataUrlCodec.encodeBytes(bytes, "audio/wav")
}

@JestSuite
val wave6MediaAudioTracksSuite: JestSuiteNode = jestSuite("Wave6MediaAudioTracksTest") {

    it("exercises Audio/AudioContext/OfflineAudioContext call-as-function, Track element properties, TrackEvent, and audioTracks/videoTracks indexing", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6AudioTracksRuntime(jsErrors = jsErrors)
        try {
            val wavUrl = buildWave6WavDataUrl()
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="vid" width="320" height="180">
                    <track id="trk" kind="captions" srclang="en" label="English" src="sub.vtt" default>
                  </video>
                  <script>
                    window.__at6 = {};
                    var a1 = Audio('$wavUrl');
                    var ctx1 = AudioContext();
                    var off1 = OfflineAudioContext(1, 256, 8000);
                    window.__at6.ctorsOk = (a1 instanceof HTMLAudioElement) &&
                      (ctx1 instanceof AudioContext) &&
                      (off1 instanceof OfflineAudioContext);

                    var te = TrackEvent('addtrack', { track: null });
                    window.__at6.trackEvtOk = (te instanceof TrackEvent) && (te.type === 'addtrack');

                    var trk = document.getElementById('trk');
                    trk.track.mode = 'showing';
                    trk.track.mode = 'invalid-mode';
                    var modeAfter = trk.track.mode;
                    trk.src = null;
                    var readyAfterNull = trk.readyState;
                    trk.src = 'next.vtt';
                    window.__at6.trackPropOk = (modeAfter === 'showing') && (readyAfterNull === 0) && (trk.readyState === 2);

                    var vid = document.getElementById('vid');
                    var srcNode = ctx1.createMediaElementSource(vid);
                    var an = ctx1.createAnalyser();
                    an.smoothingTimeConstant = 0.5;
                    an.minDecibels = -90;
                    an.maxDecibels = -10;
                    srcNode.connect(an);
                    an.connect(ctx1.destination);
                    window.__at6.analyserProps = an.smoothingTimeConstant + '|' + an.minDecibels + '|' + an.maxDecibels;

                    vid.src = '$wavUrl';
                    window.__at6.durationOk = vid.duration > 0;
                    window.__at6.bufferedLen = vid.buffered.length;

                    var v2 = document.createElement('video');
                    var ms = new MediaSource();
                    v2.src = URL.createObjectURL(ms);
                    ms.addEventListener('sourceopen', function() {
                      ms.addSourceBuffer('audio/mp4; codecs="mp4a.40.2"');
                      ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                      window.__at6.atStrOk = (v2.audioTracks.length > 0) && (v2.audioTracks['0'] === v2.audioTracks[0]);
                      window.__at6.vtStrOk = (v2.videoTracks.length > 0) && (v2.videoTracks['0'] === v2.videoTracks[0]);
                      v2.audioTracks[0].enabled = false;
                      v2.audioTracks[0].enabled = true;
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://media-audio6.test/"
            )
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("String(window.__at6.ctorsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__at6.trackEvtOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__at6.trackPropOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__at6.analyserProps").second).toEqual("0.5|-90|-10")
            expect(runtime.evaluateJavaScript("String(window.__at6.durationOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__at6.bufferedLen > 0)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__at6.atStrOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__at6.vtStrOk)").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises WebAudioEngine BufferSourceNode non-looping exhaustion, AnalyserNode props, WebWavDecoder invalid input, and MediaWebViewExtension register/unregister", timeoutMs = 15_000L) {
        val engine = WebAudioEngine(sampleRate = 8000.0)
        val bufSrc = engine.createBufferSource()
        bufSrc.buffer = WebAudioEngine.AudioBufferModel(
            numberOfChannels = 1,
            length = 4,
            bufferSampleRate = 8000,
            channelData = arrayOf(floatArrayOf(0.5f, -0.5f, 0.25f, -0.25f))
        )
        bufSrc.loop = false
        bufSrc.start(0.0)

        val analyser = engine.createAnalyser()
        analyser.smoothingTimeConstant = 0.75f
        analyser.minDecibels = -85f
        analyser.maxDecibels = -5f
        expect(analyser.smoothingTimeConstant).toEqual(0.75f)
        expect(analyser.minDecibels).toEqual(-85f)
        expect(analyser.maxDecibels).toEqual(-5f)

        bufSrc.connect(analyser)
        analyser.connect(engine.destination)
        engine.pumpSamples(16)
        analyser.dispose()

        // WebWavDecoder unsupported format / short input
        expect(WebWavDecoder.decodeOrNull(ByteArray(12))).toBeNull()
        val badFmtWav = ByteArray(44).apply {
            "RIFF".encodeToByteArray().copyInto(this, 0)
            "WAVE".encodeToByteArray().copyInto(this, 8)
            "fmt ".encodeToByteArray().copyInto(this, 12)
            this[16] = 16
            this[20] = 99 // invalid audio format
            "data".encodeToByteArray().copyInto(this, 36)
        }
        expect(WebWavDecoder.decodeOrNull(badFmtWav)).toBeNull()

        // MediaWebViewFeaturePlugin unknown command + Extension unregister/register
        MediaWebViewExtension.register()
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-media-host-6",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        expect(MediaWebViewFeaturePlugin.handleHostPluginRequest("media.unknown", null, hostCtx)).toBeNull()
        MediaWebViewExtension.unregister()
        expect(WebViewFeaturePluginRegistry.find(MediaWebViewFeaturePlugin.pluginId)).toBeNull()
        MediaWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(MediaWebViewFeaturePlugin.pluginId)).toBe(MediaWebViewFeaturePlugin)
    }
}
