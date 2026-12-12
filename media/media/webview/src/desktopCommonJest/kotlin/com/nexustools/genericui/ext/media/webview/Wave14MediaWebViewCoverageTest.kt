package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun w14Concat(vararg parts: ByteArray): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var pos = 0
    for (p in parts) {
        p.copyInto(out, pos)
        pos += p.size
    }
    return out
}

private fun w14Be32(v: Int): ByteArray = byteArrayOf(
    ((v ushr 24) and 0xFF).toByte(),
    ((v ushr 16) and 0xFF).toByte(),
    ((v ushr 8) and 0xFF).toByte(),
    (v and 0xFF).toByte()
)

private fun w14Mp4Box(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    w14Be32(out.size).copyInto(out, 0)
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w14Mp4BoxZeroSize(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w14EbmlVint(len: Int): ByteArray = when {
    len < 0x7F -> byteArrayOf((0x80 or len).toByte())
    len < 0x3FFF -> byteArrayOf((0x40 or (len ushr 8)).toByte(), (len and 0xFF).toByte())
    else -> byteArrayOf(
        (0x10 or (len ushr 24)).toByte(),
        ((len ushr 16) and 0xFF).toByte(),
        ((len ushr 8) and 0xFF).toByte(),
        (len and 0xFF).toByte()
    )
}

private fun w14EbmlElement(idBytes: ByteArray, payload: ByteArray, explicitSizeBytes: ByteArray? = null): ByteArray {
    val sz = explicitSizeBytes ?: w14EbmlVint(payload.size)
    return w14Concat(idBytes, sz, payload)
}

private fun w14BeUint(value: Long, byteLen: Int): ByteArray {
    val out = ByteArray(byteLen)
    for (i in 0 until byteLen) {
        out[i] = ((value ushr ((byteLen - 1 - i) * 8)) and 0xFFL).toByte()
    }
    return out
}

private fun w14BeFloat64(value: Double): ByteArray = w14BeUint(value.toBits(), 8)

private fun w14BuildWebmInitWithDuration(durationTicks: Double = 6000.0): ByteArray {
    val ebmlHeader = w14EbmlElement(
        byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
        w14Concat(
            w14EbmlElement(byteArrayOf(0x42, 0x86.toByte()), byteArrayOf(0x01)),
            w14EbmlElement(byteArrayOf(0x42, 0x82.toByte()), "webm".encodeToByteArray())
        )
    )
    val timecodeScale = w14EbmlElement(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), w14BeUint(1_000_000L, 4))
    val durationElem = w14EbmlElement(byteArrayOf(0x44, 0x89.toByte()), w14BeFloat64(durationTicks))
    val info = w14EbmlElement(byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66), w14Concat(timecodeScale, durationElem))
    val trackEntry = w14EbmlElement(
        byteArrayOf(0xAE.toByte()),
        w14Concat(
            w14EbmlElement(byteArrayOf(0xD7.toByte()), byteArrayOf(0x01)),
            w14EbmlElement(byteArrayOf(0x83.toByte()), byteArrayOf(0x01)),
            w14EbmlElement(byteArrayOf(0x86.toByte()), "V_VP9".encodeToByteArray())
        )
    )
    val tracks = w14EbmlElement(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), trackEntry)
    val voidPadding = w14EbmlElement(byteArrayOf(0xEC.toByte()), byteArrayOf(0x00, 0x00))
    val unknownSizeVint = byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    val seg = w14EbmlElement(
        byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67),
        w14Concat(voidPadding, info, tracks),
        explicitSizeBytes = unknownSizeVint
    )
    return w14Concat(ebmlHeader, seg)
}

private fun w14BuildWebmCluster(timecodeMs: Long, unknownSize: Boolean = false): ByteArray {
    val tcElem = w14EbmlElement(byteArrayOf(0xE7.toByte()), w14BeUint(timecodeMs, 2))
    val simpleBlock = w14EbmlElement(
        byteArrayOf(0xA3.toByte()),
        byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte(), 0xAA.toByte(), 0xBB.toByte())
    )
    val unknownSizeVint = byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    return w14EbmlElement(
        byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75),
        w14Concat(tcElem, simpleBlock),
        explicitSizeBytes = if (unknownSize) unknownSizeVint else null
    )
}

private fun w14BuildWavBytes(): ByteArray {
    val sampleRate = 8000
    val numSamples = 160
    val dataSize = numSamples * 2
    val bytes = ByteArray(44 + dataSize)
    "RIFF".encodeToByteArray().copyInto(bytes, 0)
    val riffSize = 36 + dataSize
    bytes[4] = (riffSize and 0xFF).toByte()
    bytes[5] = ((riffSize ushr 8) and 0xFF).toByte()
    "WAVEfmt ".encodeToByteArray().copyInto(bytes, 8)
    bytes[16] = 16
    bytes[20] = 1
    bytes[22] = 1
    bytes[24] = (sampleRate and 0xFF).toByte()
    bytes[25] = ((sampleRate ushr 8) and 0xFF).toByte()
    bytes[28] = ((sampleRate * 2) and 0xFF).toByte()
    bytes[29] = (((sampleRate * 2) ushr 8) and 0xFF).toByte()
    bytes[32] = 2
    bytes[34] = 16
    "data".encodeToByteArray().copyInto(bytes, 36)
    bytes[40] = (dataSize and 0xFF).toByte()
    bytes[41] = ((dataSize ushr 8) and 0xFF).toByte()
    return bytes
}

private fun w14CreateRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_MEDIA to true
    ),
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
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave14MediaWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave14MediaWebViewCoverage") {

    it("covers NjsMediaSourceBridge WebM slicing, zero-append, duration fallback, EME events/array-like configs, TrackEvent, NjsMediaAndAudioBridge error/readyState, and MediaWebViewFeaturePlugin", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = w14CreateRuntime(jsErrors = jsErrors)
        try {
            val webmInit = w14BuildWebmInitWithDuration(5000.0)
            val cluster0 = w14BuildWebmCluster(0L, unknownSize = false)
            val cluster1 = w14BuildWebmCluster(2000L, unknownSize = true)
            val cluster2 = w14BuildWebmCluster(4000L, unknownSize = false)
            val webmStream = w14Concat(webmInit, cluster0, cluster1, cluster2)

            // Also cover parse/slice with finite top-level Segment and invalid/empty streams via bridge helper
            val bridge = NjsMediaSourceBridge(
                context = runtime.pluginContext,
                trackListController = WebMediaTrackListController(runtime.pluginContext)
            )
            val sliced0 = bridge.assembleWebmFromKeyframeCluster(webmStream, 1.5, 1_000_000L)
            expect(sliced0 != null).toBe(true)
            val slicedNull = bridge.assembleWebmFromKeyframeCluster(byteArrayOf(0x00, 0x01, 0x02), 0.0, 1_000_000L)
            expect(slicedNull).toBeNull()

            val mvhd = ByteArray(20).apply {
                w14Be32(1000).copyInto(this, 12)
                w14Be32(2000).copyInto(this, 16)
            }
            val hdlrVide = ByteArray(24).apply { "vide".encodeToByteArray().copyInto(this, 8) }
            val mp4ZeroBox = w14Mp4Box(
                "moov",
                w14Concat(
                    w14Mp4Box("mvhd", mvhd),
                    w14Mp4BoxZeroSize("trak", w14Mp4Box("mdia", w14Mp4Box("hdlr", hdlrVide)))
                )
            )

            val webmInitLit = webmInit.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val cluster0Lit = cluster0.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val cluster2Lit = cluster2.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val mp4Lit = mp4ZeroBox.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val wavB64 = KNodeBuffer.wrap(w14BuildWavBytes()).toString(KNodeBufferEncoding.BASE64)
            val wavUrl = "data:audio/wav;base64,$wavB64"

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="d"></div>
                  <video id="vw" width="320" height="180"></video>
                  <video id="vm" width="320" height="180"></video>
                  <video id="vbad" src="https://nonexistent.invalid/missing.mp4"></video>
                  <audio id="aw" src="$wavUrl"></audio>
                  <audio id="araw" src="data:application/octet-stream;base64,AAAA"></audio>
                </body></html>
                """.trimIndent(),
                "https://media-w14.test/index.html"
            )

            val setupJs = """
                (function() {
                  window.__w14 = {
                    done: false,
                    eventsOk: false,
                    emeArrayLikeOk: false,
                    trackEvtOk: false,
                    durWebm: 0,
                    audioDur: 0,
                    rawAudioDur: 0,
                    readyDuringMse: 0,
                    badSrcLen: 0
                  };

                  const vw = document.getElementById('vw');
                  const vm = document.getElementById('vm');
                  const vbad = document.getElementById('vbad');
                  const aw = document.getElementById('aw');
                  const araw = document.getElementById('araw');

                  // Trigger loadMediaElementSource failure catch & boolean attribute false toggles
                  vbad.autoplay = true;
                  vbad.autoplay = false;
                  vbad.loop = true;
                  vbad.loop = false;
                  vbad.controls = true;
                  vbad.controls = false;
                  window.__w14.badSrcLen = vbad.currentSrc.length;
                  window.__w14.audioDur = aw.duration;
                  window.__w14.rawAudioDur = araw.duration;

                  // MediaEncryptedEvent, MediaKeyMessageEvent, TrackEvent constructors
                  const encEvt = new MediaEncryptedEvent('encrypted', {
                    initDataType: 'cenc',
                    initData: new Uint8Array([1, 2, 3, 4]).buffer
                  });
                  const msgEvt1 = new MediaKeyMessageEvent('message', {
                    messageType: 'license-request',
                    message: new Uint8Array([5, 6]).buffer
                  });
                  const msgEvt2 = new MediaKeyMessageEvent('message');
                  const trEvt1 = new TrackEvent('addtrack', { track: { id: 't0' } });
                  const trEvt2 = new TrackEvent('removetrack');
                  window.__w14.eventsOk = (encEvt.initDataType === 'cenc' && msgEvt1.messageType === 'license-request' && msgEvt2.message.byteLength === 0);
                  window.__w14.trackEvtOk = (trEvt1.track && trEvt1.track.id === 't0' && trEvt2.track === null);

                  // EME with array-like non-Array configsArg & empty keys array
                  navigator.requestMediaKeySystemAccess('org.w3.clearkey', {
                    length: 1,
                    '0': {
                      initDataTypes: ['cenc'],
                      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }]
                    }
                  }).then(function(acc) {
                    return acc.createMediaKeys();
                  }).then(function(mk) {
                    window.__w14.emeArrayLikeOk = !!mk;
                    const s = mk.createSession('temporary');
                    const emptyKeys = JSON.stringify({ keys: [] });
                    const u = new Uint8Array(emptyKeys.length);
                    for (let i = 0; i < emptyKeys.length; i++) u[i] = emptyKeys.charCodeAt(i);
                    return s.update(u).catch(function() { return true; });
                  });

                  // WebM MSE with multi-cluster + empty appendBuffer + duration from buffered/EBML
                  const msWebm = new MediaSource();
                  vw.src = URL.createObjectURL(msWebm);
                  msWebm.addEventListener('sourceopen', function() {
                    const sb = msWebm.addSourceBuffer('video/webm; codecs="vp9"');
                    const sbByKey = msWebm.sourceBuffers['0'];
                    let step = 0;
                    sb.addEventListener('updateend', function() {
                      step++;
                      if (step === 1) {
                        // Append empty Uint8Array after initial feed to hit newBytes <= 0 branch
                        sb.appendBuffer(new Uint8Array(0));
                      } else if (step === 2) {
                        sb.appendBuffer(new Uint8Array([$cluster2Lit]));
                      } else if (step === 3) {
                        window.__w14.readyDuringMse = vw.readyState;
                        window.__w14.durWebm = vw.duration;
                        msWebm.endOfStream();
                        window.__w14.done = (sbByKey === sb);
                      }
                    });
                    sb.appendBuffer(new Uint8Array([$webmInitLit, $cluster0Lit]));
                  });

                  // MP4 with size-0 nested trak box
                  const msMp4 = new MediaSource();
                  vm.src = URL.createObjectURL(msMp4);
                  msMp4.addEventListener('sourceopen', function() {
                    const sbM = msMp4.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                    sbM.addEventListener('updateend', function() {
                      const _at = vm.audioTracks['0'];
                      const _vt = vm.videoTracks['0'];
                      msMp4.endOfStream();
                    });
                    sbM.appendBuffer(new Uint8Array([$mp4Lit]));
                  });
                })();
            """.trimIndent()

            runtime.evaluateJavaScript(setupJs)
            repeat(35) { runtime.stepPeriodicTick(10f) }

            expect(runtime.evaluateJavaScript("String(window.__w14.done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14.eventsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14.emeArrayLikeOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14.trackEvtOk)").second).toEqual("true")
            expect((runtime.evaluateJavaScript("window.__w14.audioDur").second?.toDoubleOrNull() ?: 0.0) > 0.0).toBe(true)
            expect(runtime.evaluateJavaScript("String(window.__w14.rawAudioDur)").second).toEqual("1")

            // MediaWebViewFeaturePlugin.captureCanvasToImageBuffer non-video element -> null
            val divEl = runtime.engine.document.getElementById("d")!!
            expect(MediaWebViewFeaturePlugin.captureCanvasToImageBuffer(divEl, runtime.engine)).toBeNull()

            // WebAudioEngine.MediaElementSourceNode playCursorFrames property + renderMonoBlock
            val vwEl = runtime.engine.document.getElementById("vw")!!
            val audioEngine = WebAudioEngine()
            val mediaSourceNode = WebAudioEngine.MediaElementSourceNode(audioEngine, vwEl)
            mediaSourceNode.playCursorFrames = 10
            expect(mediaSourceNode.playCursorFrames).toBe(10)
            val mono = mediaSourceNode.renderMonoBlock(64, 0L)
            expect(mono.size).toBe(64)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
