package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.alien.MediaAlienExtension
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private fun createMediaCompanionRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true),
    allowFileAccess: Boolean = false,
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    MediaWebViewExtension.register()
    MediaWebViewFeaturePlugin.registerAlienExtensions()
    return WebViewWorkerRuntime(
        initialWidth = 1024,
        initialHeight = 768,
        enableJavaScript = true,
        allowFileAccess = allowFileAccess,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { name, payload -> "host:$name:$payload" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun resolveMediaWebViewSuiteDir(): String {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    val candidates = listOf(
        "src/desktopCommonJest/resources/webview-suite",
        "extensions/media/media/webview/src/desktopCommonJest/resources/webview-suite",
        "build/processedResources/jvm/test/webview-suite",
        "../src/desktopCommonJest/resources/webview-suite",
        "D:/Projects/GenericUI/extensions/media/media/webview/src/desktopCommonJest/resources/webview-suite"
    )
    for (candidate in candidates) {
        if (KNode.fs.existsSync("$candidate/14-media-video-element-playback-and-controls.html") &&
            KNode.fs.existsSync("$candidate/15-media-audio-and-webaudio-analyzer.html")
        ) {
            return KNode.fs.realpathSync(candidate).replace('\\', '/').trimEnd('/')
        }
    }
    error("Could not locate media webview-suite test resources")
}

private fun runHtmlComplianceSuite(suiteName: String) {
    val suiteDir = resolveMediaWebViewSuiteDir()
    val fileUrl = if (suiteDir.startsWith("/")) {
        "file://$suiteDir/$suiteName"
    } else {
        "file:///$suiteDir/$suiteName"
    }
    val jsErrors = ArrayList<String>()
    val runtime = createMediaCompanionRuntime(
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true),
        allowFileAccess = true,
        jsErrors = jsErrors
    )
    try {
        runtime.loadUrl(fileUrl)
        val probeExpr =
            "(function () {" +
                " var s = window.__suiteSummary;" +
                " if (!s) return '';" +
                " return s.passed + '|' + s.total + '|' + s.failed + '|' + JSON.stringify(s.failures || []);" +
                "})();"
        var summaryLine: String? = null
        for (attempt in 0 until 240) {
            runtime.stepPeriodicTick(16f)
            val evalOut = runtime.evaluateJavaScript(probeExpr).second
            if (!evalOut.isNullOrBlank()) {
                summaryLine = evalOut
                break
            }
            runBlocking { delay(25L) }
        }
        if (summaryLine.isNullOrBlank()) {
            throw AssertionError("Timed out waiting for __suiteSummary on '$suiteName' (jsErrors=$jsErrors)")
        }
        val parts = summaryLine.split('|', limit = 4)
        expect(parts.size >= 3).toBe(true)
        val passed = parts[0].toInt()
        val total = parts[1].toInt()
        val failed = parts[2].toInt()
        val failures = parts.getOrElse(3) { "[]" }
        expect(total > 0).toBe(true)
        if (failed != 0) {
            throw AssertionError("Suite '$suiteName' had $failed/$total failure(s): $failures")
        }
        expect(failed).toEqual(0)
        expect(passed).toEqual(total)
        expect(jsErrors).toEqual(emptyList<String>())
    } finally {
        runtime.dispose()
    }
}

@JestSuite
val mediaWebViewCompanionSuite: JestSuiteNode = jestSuite("MediaWebViewCompanionTest") {

    it("registersMediaWebViewExtensionAndAlienPluginIdempotently", timeoutMs = 15_000L) {
        MediaWebViewExtension.register()
        MediaWebViewExtension.register()
        MediaWebViewFeaturePlugin.registerAlienExtensions()

        expect(MediaWebViewExtension.isRegistered).toBe(true)
        expect(WebViewFeaturePluginRegistry.find("genericui.media")).toBe(MediaWebViewFeaturePlugin)
        expect(WebViewFeaturePluginRegistry.all().count { it.pluginId == "genericui.media" }).toBe(1)
        expect(MediaAlienExtension.isRegistered).toBe(true)
    }

    it("mediaElementsAudioConstructorTracksAndWebAudioApisWorkEndToEnd", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createMediaCompanionRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <video id="vid" width="320" height="240" poster="poster.png" preload="metadata"></video>
                  <audio id="aud">
                    <track id="trk" label="English" srclang="en" kind="captions" default
                           src="data:text/vtt,WEBVTT%0A%0A00:00.000%20--%3E%2000:02.000%0AHello%20VTT" />
                  </audio>
                  <script>
                    // 1. Build 16-bit mono PCM WAV data URI
                    const sampleCount = 1024;
                    const wavAb = new ArrayBuffer(44 + sampleCount * 2);
                    const dv = new DataView(wavAb);
                    const writeStr = (off, s) => { for (let i = 0; i < s.length; i++) dv.setUint8(off + i, s.charCodeAt(i)); };
                    writeStr(0, 'RIFF');
                    dv.setUint32(4, 36 + sampleCount * 2, true);
                    writeStr(8, 'WAVE');
                    writeStr(12, 'fmt ');
                    dv.setUint32(16, 16, true);
                    dv.setUint16(20, 1, true);
                    dv.setUint16(22, 1, true);
                    dv.setUint32(24, 44100, true);
                    dv.setUint32(28, 88200, true);
                    dv.setUint16(32, 2, true);
                    dv.setUint16(34, 16, true);
                    writeStr(36, 'data');
                    dv.setUint32(40, sampleCount * 2, true);
                    for (let i = 0; i < sampleCount; i++) {
                      const s = Math.sin((2 * Math.PI * 440 * i) / 44100);
                      dv.setInt16(44 + i * 2, Math.round(s * 16000), true);
                    }
                    const wavU8 = new Uint8Array(wavAb);
                    let binStr = '';
                    for (let i = 0; i < wavU8.length; i++) binStr += String.fromCharCode(wavU8[i]);
                    const wavDataUrl = 'data:audio/wav;base64,' + btoa(binStr);

                    // 2. HTMLMediaElement, HTMLVideoElement, HTMLAudioElement, HTMLTrackElement, Audio()
                    const aud = document.getElementById('aud');
                    const vid = document.getElementById('vid');
                    const trk = document.getElementById('trk');
                    const ctorAudio = new Audio(wavDataUrl);

                    const mediaEvents = [];
                    aud.addEventListener('volumechange', () => mediaEvents.push('vol'));
                    aud.addEventListener('ratechange', () => mediaEvents.push('rate'));
                    aud.addEventListener('play', () => mediaEvents.push('play'));
                    aud.addEventListener('pause', () => mediaEvents.push('pause'));
                    aud.addEventListener('seeked', () => mediaEvents.push('seek'));

                    aud.src = wavDataUrl;
                    aud.load();
                    aud.volume = 0.5;
                    aud.muted = true;
                    aud.playbackRate = 1.5;
                    aud.loop = true;
                    aud.controls = true;
                    aud.autoplay = true;
                    aud.currentTime = 0.01;
                    aud.play();
                    aud.pause();

                    const protoOk = (vid instanceof HTMLVideoElement) &&
                      (vid instanceof HTMLMediaElement) &&
                      (aud instanceof HTMLAudioElement) &&
                      (aud instanceof HTMLMediaElement) &&
                      (ctorAudio instanceof HTMLAudioElement) &&
                      (trk instanceof HTMLTrackElement) &&
                      HTMLTrackElement.LOADED === 2 &&
                      trk.readyState === 2 &&
                      trk.track.kind === 'captions';

                    // 3. AudioContext & webkitAudioContext
                    const AC = window.AudioContext || window.webkitAudioContext;
                    const ac = new AC({ sampleRate: 44100 });
                    const osc = ac.createOscillator();
                    osc.type = 'sawtooth';
                    osc.frequency.value = 440;
                    osc.frequency.setValueAtTime(880, 0);
                    osc.frequency.linearRampToValueAtTime(440, 0.1);
                    osc.detune.value = 0;

                    const gain = ac.createGain();
                    gain.gain.value = 0.5;

                    const analyser = ac.createAnalyser();
                    analyser.fftSize = 256;
                    analyser.smoothingTimeConstant = 0.5;

                    osc.connect(gain);
                    gain.connect(analyser);
                    analyser.connect(ac.destination);
                    osc.start(0);

                    const timeBytes = new Uint8Array(analyser.frequencyBinCount);
                    const timeFloats = new Float32Array(analyser.frequencyBinCount);
                    const freqBytes = new Uint8Array(analyser.frequencyBinCount);
                    const freqFloats = new Float32Array(analyser.frequencyBinCount);
                    analyser.getByteTimeDomainData(timeBytes);
                    analyser.getFloatTimeDomainData(timeFloats);
                    analyser.getByteFrequencyData(freqBytes);
                    analyser.getFloatFrequencyData(freqFloats);

                    let nonCenterTime = false;
                    for (let i = 0; i < timeBytes.length; i++) {
                      if (timeBytes[i] !== 128) { nonCenterTime = true; break; }
                    }
                    osc.stop(1.0);
                    osc.disconnect(gain);

                    const customBuf = ac.createBuffer(1, 128, 44100);
                    const ch0 = customBuf.getChannelData(0);
                    for (let i = 0; i < 128; i++) ch0[i] = 0.25;
                    const bs = ac.createBufferSource();
                    bs.buffer = customBuf;
                    bs.loop = true;
                    bs.connect(ac.destination);
                    bs.start(0);
                    bs.stop();

                    const mes = ac.createMediaElementSource(aud);
                    mes.connect(ac.destination);

                    window.__decodedAudioOk = '';
                    ac.decodeAudioData(wavAb).then(dec => {
                      window.__decodedAudioOk = dec.numberOfChannels + ':' + dec.length + ':' + dec.sampleRate;
                    });
                    window.__decodeBadRejected = false;
                    ac.decodeAudioData(new ArrayBuffer(8)).catch(() => { window.__decodeBadRejected = true; });
                    ac.suspend().then(() => ac.resume()).then(() => { window.__acState = ac.state; });

                    // 4. OfflineAudioContext
                    const off = new OfflineAudioContext(1, 512, 44100);
                    const offOsc = off.createOscillator();
                    offOsc.frequency.value = 440;
                    offOsc.connect(off.destination);
                    offOsc.start(0);
                    window.__offlineRendered = '';
                    off.startRendering().then(rendered => {
                      const d = rendered.getChannelData(0);
                      let hasSignal = false;
                      for (let i = 0; i < d.length; i++) {
                        if (Math.abs(d[i]) > 0.01) { hasSignal = true; break; }
                      }
                      window.__offlineRendered = rendered.length + ':' + rendered.sampleRate + ':' + hasSignal;
                    });

                    window.__mediaRes = {
                      protoOk: protoOk,
                      audOk: aud.readyState === 4 && aud.networkState === 1 && aud.muted === true && aud.loop === true &&
                        aud.playbackRate === 1.5 && aud.controls === true && aud.autoplay === true &&
                        ctorAudio.preload === 'auto' &&
                        aud.textTracks.length === 1 && aud.textTracks[0].cues[0].text === 'Hello VTT',
                      vidOk: vid.videoWidth === 320 && vid.videoHeight === 240 && vid.poster === 'poster.png' &&
                        vid.preload === 'metadata' && vid.canPlayType('video/mp4') !== '' && aud.canPlayType('audio/wav') !== '',
                      mediaEvts: mediaEvents.join(','),
                      audioOk: ac.sampleRate === 44100 && ac.currentTime > 0 && analyser.frequencyBinCount === 128 && nonCenterTime &&
                        off.length === 512 && typeof webkitAudioContext === 'function'
                    };
                  </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://media.local/index.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__mediaRes.protoOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mediaRes.audOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mediaRes.vidOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mediaRes.audioOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__decodedAudioOk").second).toEqual("1:1024:44100")
            expect(runtime.evaluateJavaScript("window.__decodeBadRejected").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__acState").second).toEqual("running")
            expect(runtime.evaluateJavaScript("window.__offlineRendered").second).toEqual("512:44100:true")
            val evts = runtime.evaluateJavaScript("window.__mediaRes.mediaEvts").second.orEmpty()
            expect(evts.contains("vol")).toBe(true)
            expect(evts.contains("rate")).toBe(true)
            expect(evts.contains("play")).toBe(true)
            expect(evts.contains("pause")).toBe(true)
            expect(evts.contains("seek")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("webAudioEngineDirectSynthesisAndWavDecoderWorkCorrectly", timeoutMs = 15_000L) {
        val engine = WebAudioEngine(48000.0)
        try {
            val osc = engine.createOscillator()
            val gain = engine.createGain()
            val analyser = engine.createAnalyser()
            analyser.fftSize = 512
            analyser.minDecibels = -90f
            analyser.maxDecibels = -10f
            expect(analyser.frequencyBinCount).toEqual(256)

            osc.frequencyHz = 440.0
            osc.detuneCents = 1200.0
            osc.connect(gain)
            gain.gainValue = 0.5
            gain.connect(analyser)
            analyser.connect(engine.destination)
            osc.start(0.0)

            for (wave in listOf("sine", "square", "sawtooth", "triangle")) {
                osc.type = wave
                val block = analyser.renderMonoBlock(256, 0L)
                expect(block.any { abs(it) > 0.01f }).toBe(true)
                expect(block.all { abs(it) <= 0.51f }).toBe(true)
            }

            osc.stop(0.01)
            val afterStop = osc.renderMonoBlock(64, 4800L)
            expect(afterStop.all { it == 0f }).toBe(true)

            val buf = engine.createBuffer(2, 4, 48000)
            expect(buf.duration > 0.0).toBe(true)
            buf.channelData[0][0] = 0.8f
            buf.channelData[0][1] = -0.8f
            val bs = engine.createBufferSource()
            bs.buffer = buf
            bs.loop = true
            bs.start(0.0)
            val looped = bs.renderMonoBlock(8, 0L)
            expect(looped[0]).toEqual(0.8f)
            expect(looped[4]).toEqual(0.8f)
            bs.stop()
            expect(bs.renderMonoBlock(4, 0L).all { it == 0f }).toBe(true)

            val mediaEl = WebDomElement("audio")
            val mes = engine.createMediaElementSource(mediaEl)
            val emptyMesBlock = mes.renderMonoBlock(64, 0L)
            expect(emptyMesBlock.all { it == 0f }).toBe(true)

            val frames = 16
            val wav = ByteArray(44 + frames * 2)
            fun putAscii(off: Int, s: String) { for (i in s.indices) wav[off + i] = s[i].code.toByte() }
            fun putIntLE(off: Int, v: Int) {
                wav[off] = (v and 0xFF).toByte()
                wav[off + 1] = ((v ushr 8) and 0xFF).toByte()
                wav[off + 2] = ((v ushr 16) and 0xFF).toByte()
                wav[off + 3] = ((v ushr 24) and 0xFF).toByte()
            }
            fun putShortLE(off: Int, v: Int) {
                wav[off] = (v and 0xFF).toByte()
                wav[off + 1] = ((v ushr 8) and 0xFF).toByte()
            }
            putAscii(0, "RIFF"); putIntLE(4, 36 + frames * 2); putAscii(8, "WAVE")
            putAscii(12, "fmt "); putIntLE(16, 16); putShortLE(20, 1); putShortLE(22, 2)
            putIntLE(24, 48000); putIntLE(28, 96000); putShortLE(32, 2); putShortLE(34, 8)
            putAscii(36, "data"); putIntLE(40, frames * 2)
            for (i in 0 until frames * 2) {
                wav[44 + i] = (128 + (40 * sin(2.0 * PI * i / 8.0)).toInt()).toByte()
            }
            val decoded = engine.decodeAudioData(wav)
            expect(decoded).toBeNotNull()
            expect(decoded?.numberOfChannels).toEqual(2)
            expect(decoded?.length).toEqual(frames)

            mes.decodedAudio = WebWavDecoder.decodeOrNull(wav)
            val decodedMesBlock = mes.renderMonoBlock(frames, 0L)
            expect(decodedMesBlock.any { abs(it) > 0.01f }).toBe(true)

            engine.state = "suspended"
            val beforeClock = engine.sampleClock
            engine.pumpSamples(256)
            expect(engine.sampleClock).toEqual(beforeClock)
            engine.state = "running"
            engine.pumpSamples(256)
            expect(engine.sampleClock).toEqual(beforeClock + 256L)

            osc.disconnect()
            expect(osc.outputs.isEmpty()).toBe(true)
        } finally {
            engine.disposeAll()
        }
    }

    it("capabilitiesMediaFalseDisablesBothMediaElementsAndWebAudioContexts", timeoutMs = 20_000L) {
        val runtime = createMediaCompanionRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to false)
        )
        try {
            runtime.loadHtml(
                "<html><body><video id='v' src='data:video/mp4,1'></video><audio id='a' src='data:audio/wav,1'></audio></body></html>",
                "https://cap.local/"
            )
            val vidEl = runtime.engine.document.getElementById("v")!!
            val audEl = runtime.engine.document.getElementById("a")!!
            expect(WebMediaElementController.getAttachedVideoPlayerImpl(vidEl)).toBeNull()
            expect(WebMediaElementController.getAttachedVideoPlayerImpl(audEl)).toBeNull()

            val res = runtime.evaluateJavaScript(
                """
                (function () {
                  var vid = document.getElementById('v');
                  var aud = document.getElementById('a');
                  var acErr = false;
                  try { new AudioContext(); } catch (e) { acErr = true; }
                  var webkitAcErr = false;
                  try { new webkitAudioContext(); } catch (e) { webkitAcErr = true; }
                  var offlineErr = false;
                  try { new OfflineAudioContext(1, 256, 44100); } catch (e) { offlineErr = true; }
                  return [
                    vid.readyState === 0,
                    aud.readyState === 0,
                    vid.canPlayType('video/mp4') === '',
                    aud.canPlayType('audio/wav') === '',
                    acErr,
                    webkitAcErr,
                    offlineErr
                  ].join('|');
                })();
                """.trimIndent()
            )
            expect(res.second).toEqual("true|true|true|true|true|true|true")
        } finally {
            runtime.dispose()
        }
    }

    it("disposesAudioEnginesAndMediaBackingImplsOnDocumentNavigation", timeoutMs = 20_000L) {
        val runtime = createMediaCompanionRuntime(capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true))
        try {
            runtime.loadHtml(
                """
                <html><body>
                  <video id="v" width="120" height="80"></video>
                  <script>
                    window.__ac = new AudioContext();
                  </script>
                </body></html>
                """.trimIndent(),
                "https://dispose.local/one.html"
            )
            val vidEl = runtime.engine.document.getElementById("v")!!
            val videoImpl = WebMediaElementController.getAttachedVideoPlayerImpl(vidEl)
            expect(videoImpl).toBeNotNull()
            val enginesBefore = WebMediaElementController.getOrCreateAudioEngines(runtime.engine).toList()
            expect(enginesBefore.size).toEqual(1)
            expect(enginesBefore[0].state).toEqual("running")

            runtime.loadHtml("<html><body><p>two</p></body></html>", "https://dispose.local/two.html")

            expect(enginesBefore[0].state).toEqual("closed")
            expect(videoImpl?.isDisposed).toBe(true)
            expect(WebMediaElementController.getOrCreateAudioEngines(runtime.engine).isEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("complianceSuite14VideoElementPlaybackAndControlsPasses", timeoutMs = 45_000L) {
        runHtmlComplianceSuite("14-media-video-element-playback-and-controls.html")
    }

    it("complianceSuite15AudioAndWebAudioAnalyzerPasses", timeoutMs = 45_000L) {
        runHtmlComplianceSuite("15-media-audio-and-webaudio-analyzer.html")
    }

    it("posterLoadingCachingAndCssObjectFitSyncWorkEndToEnd", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createMediaCompanionRuntime(jsErrors = jsErrors)
        try {
            val redPosterPng = ImageLoader.encode(
                ImageBuffer(16, 12, PixelFormat.RGBA_8888).apply {
                    for (y in 0 until height) {
                        for (x in 0 until width) {
                            setPixel(x, y, RgbaColor(230, 30, 30, 255))
                        }
                    }
                },
                ImageEncodeOptions(format = ImageFormat.PNG)
            )
            val bluePosterPng = ImageLoader.encode(
                ImageBuffer(20, 10, PixelFormat.RGBA_8888).apply {
                    for (y in 0 until height) {
                        for (x in 0 until width) {
                            setPixel(x, y, RgbaColor(20, 90, 235, 255))
                        }
                    }
                },
                ImageEncodeOptions(format = ImageFormat.PNG)
            )

            val fetchedUrls = ArrayList<String>()
            runtime.engine.resourceLoader.customFetcher = { rawUrl, baseUrl ->
                val resolved = runtime.engine.resourceLoader.resolveUrl(rawUrl, baseUrl)
                fetchedUrls.add(resolved)
                when (resolved) {
                    "https://poster.local/media/thumb-red.png" -> WebResourceResult(
                        url = resolved,
                        status = 200,
                        statusText = "OK",
                        mimeType = "image/png",
                        bytes = redPosterPng
                    )
                    "https://poster.local/media/thumb-blue.png" -> WebResourceResult(
                        url = resolved,
                        status = 200,
                        statusText = "OK",
                        mimeType = "image/png",
                        bytes = bluePosterPng
                    )
                    else -> null
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    #v-cover { width: 120px; height: 90px; object-fit: cover; border-radius: 12px; }
                    #v-stretch { width: 100px; height: 60px; object-fit: fill; }
                    #v-contain { width: 100px; height: 60px; object-fit: contain; }
                  </style>
                </head>
                <body>
                  <video id="v-cover" poster="media/thumb-red.png"></video>
                  <video id="v-stretch"></video>
                  <video id="v-contain"></video>
                </body>
                </html>
                """.trimIndent(),
                "https://poster.local/watch.html"
            )
            runtime.engine.ensureLayoutSynced()

            val vCoverEl = runtime.engine.document.getElementById("v-cover")!!
            val vStretchEl = runtime.engine.document.getElementById("v-stretch")!!
            val vContainEl = runtime.engine.document.getElementById("v-contain")!!

            val coverImpl = WebMediaElementController.getAttachedVideoPlayerImpl(vCoverEl)!!
            val stretchImpl = WebMediaElementController.getAttachedVideoPlayerImpl(vStretchEl)!!
            val containImpl = WebMediaElementController.getAttachedVideoPlayerImpl(vContainEl)!!

            expect(coverImpl.getResizeMode()).toEqual(VideoResizeMode.FILL)
            expect(stretchImpl.getResizeMode()).toEqual(VideoResizeMode.STRETCH)
            expect(containImpl.getResizeMode()).toEqual(VideoResizeMode.FIT)

            expect(fetchedUrls.count { it == "https://poster.local/media/thumb-red.png" }).toEqual(1)
            expect(coverImpl.posterImage?.width).toEqual(16)
            expect(coverImpl.posterImage?.height).toEqual(12)

            // Repeated layout/node sync with unchanged poster URL must hit cache and not refetch
            WebMediaElementController.createOrUpdateMediaAlienNode(vCoverEl, runtime.engine)
            WebMediaElementController.createOrUpdateMediaAlienNode(vCoverEl, runtime.engine)
            expect(fetchedUrls.count { it == "https://poster.local/media/thumb-red.png" }).toEqual(1)

            // Render frame and verify poster pixels appear inside video element bounds
            val rendered = runtime.engine.session.renderFrameToBuffer(16.67f)
            val bounds = coverImpl.node.bounds
            val centerPx = rendered.getPixel(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2)
            expect(centerPx.r > 180 && centerPx.g < 60).toBe(true)

            // Mutate CSS object-fit via inline style and poster attribute via JS
            runtime.evaluateJavaScript(
                """
                const vc = document.getElementById('v-cover');
                vc.style.objectFit = 'contain';
                vc.poster = 'media/thumb-blue.png';
                """.trimIndent()
            )
            runtime.engine.ensureLayoutSynced()
            expect(coverImpl.getResizeMode()).toEqual(VideoResizeMode.FIT)
            expect(fetchedUrls.count { it == "https://poster.local/media/thumb-blue.png" }).toEqual(1)
            expect(coverImpl.posterImage?.width).toEqual(20)
            expect(coverImpl.posterImage?.height).toEqual(10)

            // Removing poster clears posterImage
            runtime.evaluateJavaScript("document.getElementById('v-cover').removeAttribute('poster');")
            runtime.engine.ensureLayoutSynced()
            expect(coverImpl.posterImage).toBeNull()
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
