package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun w13Concat(vararg parts: ByteArray): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var pos = 0
    for (p in parts) {
        p.copyInto(out, pos)
        pos += p.size
    }
    return out
}

private fun w13Be32(v: Int): ByteArray = byteArrayOf(
    ((v ushr 24) and 0xFF).toByte(),
    ((v ushr 16) and 0xFF).toByte(),
    ((v ushr 8) and 0xFF).toByte(),
    (v and 0xFF).toByte()
)

private fun w13Be64(v: Long): ByteArray = ByteArray(8) { i ->
    ((v ushr ((7 - i) * 8)) and 0xFFL).toByte()
}

private fun w13Mp4Box(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    w13Be32(out.size).copyInto(out, 0)
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w13Mp4Box64(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(16 + payload.size)
    w13Be32(1).copyInto(out, 0)
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    w13Be64(out.size.toLong()).copyInto(out, 8)
    payload.copyInto(out, 16)
    return out
}

private fun w13Mp4BoxZeroSize(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w13BuildWavBytes(): ByteArray {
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

private fun w13CreateRuntime(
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
val wave13MediaWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave13MediaWebViewCoverage") {

    it("covers NjsMediaSourceBridge updating/closed/removed InvalidStateError, NotFoundError, IndexSizeError, SourceBufferList[0], moof-then-mdat, 64bit/size0 MP4, EME JWK errors, and track index getters", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = w13CreateRuntime(jsErrors = jsErrors)
        try {
            // MP4 init with 64-bit mvhd + size0 box + audio/video tracks
            val mvhd = ByteArray(20).apply {
                w13Be32(1000).copyInto(this, 12)
                w13Be32(4000).copyInto(this, 16)
            }
            val hdlrVide = ByteArray(24).apply { "vide".encodeToByteArray().copyInto(this, 8) }
            val hdlrSoun = ByteArray(24).apply { "soun".encodeToByteArray().copyInto(this, 8) }
            val trakV = w13Mp4Box("trak", w13Mp4Box("mdia", w13Mp4Box("hdlr", hdlrVide)))
            val trakA = w13Mp4Box("trak", w13Mp4Box("mdia", w13Mp4Box("hdlr", hdlrSoun)))
            val mp4Init = w13Mp4Box("moov", w13Concat(w13Mp4Box64("mvhd", mvhd), trakV, trakA))
            val tfhd = ByteArray(8).apply { w13Be32(1).copyInto(this, 4) }
            val tfdt = ByteArray(8).apply { w13Be32(0).copyInto(this, 4) }
            val trun = ByteArray(8).apply { w13Be32(1).copyInto(this, 4) }
            val moofOnly = w13Mp4Box("moof", w13Mp4Box("traf", w13Concat(w13Mp4Box("tfhd", tfhd), w13Mp4Box("tfdt", tfdt), w13Mp4Box("trun", trun))))
            val mdatOnly = w13Mp4BoxZeroSize("mdat", byteArrayOf(1, 2, 3, 4))

            val mp4InitLit = mp4Init.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val moofLit = moofOnly.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val mdatLit = mdatOnly.joinToString(",") { (it.toInt() and 0xFF).toString() }

            val wavB64 = KNodeBuffer.wrap(w13BuildWavBytes()).toString(KNodeBufferEncoding.BASE64)
            val wavUrl = "data:audio/wav;base64,$wavB64"

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="v" width="320" height="180"></video>
                  <audio id="a" src="$wavUrl"></audio>
                  <script>
                    window.__w13 = { closedErrs: [], updErrs: [], trErrs: [], remErrs: [], idxOk: false, emeErrOk: false, done: false };
                    function catchName(fn) { try { fn(); return ''; } catch(e) { return e.name || String(e); } }

                    var v = document.getElementById('v');
                    var a = document.getElementById('a');
                    // muted attribute toggle (true -> false removes attribute)
                    v.muted = true;
                    v.muted = false;
                    var aDur = a.duration;

                    // Closed MediaSource InvalidStateError checks
                    var closedMs = new MediaSource();
                    window.__w13.closedErrs.push(catchName(function() { closedMs.duration = 10; }));
                    window.__w13.closedErrs.push(catchName(function() { closedMs.addSourceBuffer('video/mp4; codecs="avc1.42E01E"'); }));
                    window.__w13.closedErrs.push(catchName(function() { closedMs.endOfStream(); }));
                    window.__w13.closedErrs.push(catchName(function() { closedMs.setLiveSeekableRange(0, 5); }));
                    window.__w13.closedErrs.push(catchName(function() { closedMs.clearLiveSeekableRange(); }));

                    var ms = new MediaSource();
                    var ms2 = new MediaSource();
                    var v2 = document.createElement('video');
                    v2.src = URL.createObjectURL(ms2);
                    v.src = URL.createObjectURL(ms);
                    ms.addEventListener('sourceopen', function() {
                      var sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E, mp4a.40.2"');
                      // SourceBufferList numeric index getter
                      var indexedSb = ms.sourceBuffers[0];
                      // TimeRanges IndexSizeError
                      var br0 = sb.buffered;
                      window.__w13.trErrs.push(catchName(function() { br0.start(0); }));
                      window.__w13.trErrs.push(catchName(function() { br0.end(0); }));

                      // Append init segment, then immediately test while updating === true
                      sb.appendBuffer(new Uint8Array([$mp4InitLit]));
                      window.__w13.updErrs.push(catchName(function() { ms.duration = 12; }));
                      window.__w13.updErrs.push(catchName(function() { ms.endOfStream(); }));
                      window.__w13.updErrs.push(catchName(function() { sb.mode = 'sequence'; }));
                      window.__w13.updErrs.push(catchName(function() { sb.timestampOffset = 1; }));
                      window.__w13.updErrs.push(catchName(function() { sb.appendBuffer(new Uint8Array([1])); }));
                      window.__w13.updErrs.push(catchName(function() { sb.remove(0, 1); }));

                      var step = 0;
                      sb.onupdateend = function() {
                        step++;
                        if (step === 1) {
                          // First append moof alone -> sets pendingMdatForSegment
                          sb.appendBuffer(new Uint8Array([$moofLit]));
                        } else if (step === 2) {
                          // Next append mdat -> completes segment
                          sb.appendBuffer(new Uint8Array([$mdatLit]));
                        } else if (step === 3) {
                          // Numeric index getters on audioTracks and videoTracks
                          var at0 = v.audioTracks[0];
                          var vt0 = v.videoTracks[0];
                          window.__w13.idxOk = (indexedSb === sb && !!at0 && !!vt0);
                          // Remove foreign sb -> NotFoundError, then remove sb and test detached errors
                          var sbOther = (ms2.readyState === 'open') ? ms2.addSourceBuffer('video/mp4; codecs="avc1.42E01E"') : null;
                          if (sbOther) {
                            window.__w13.remErrs.push(catchName(function() { ms.removeSourceBuffer(sbOther); }));
                          } else {
                            window.__w13.remErrs.push(catchName(function() { ms.removeSourceBuffer({}); }));
                          }
                          ms.endOfStream();
                          ms.removeSourceBuffer(sb);
                          window.__w13.remErrs.push(catchName(function() { sb.appendBuffer(new Uint8Array([1])); }));
                          window.__w13.remErrs.push(catchName(function() { sb.remove(0, 1); }));
                          window.__w13.remErrs.push(catchName(function() { sb.abort(); }));
                          window.__w13.done = true;
                        }
                      };
                    });

                    // EME ClearKey empty key/kid error path
                    function s2u(s) { var u = new Uint8Array(s.length); for (var i=0;i<s.length;i++) u[i]=s.charCodeAt(i); return u; }
                    navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{
                      initDataTypes: ['cenc'],
                      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }]
                    }]).then(function(acc) {
                      return acc.createMediaKeys();
                    }).then(function(mk) {
                      var s = mk.createSession('temporary');
                      var badJwk = JSON.stringify({ keys: [{ kty: 'oct', k: '', kid: '' }] });
                      return s.update(s2u(badJwk)).catch(function() {
                        window.__w13.emeErrOk = true;
                      });
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://media-w13.test/index.html"
            )
            repeat(35) { runtime.stepPeriodicTick(10f) }

            expect(runtime.evaluateJavaScript("String(window.__w13.done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w13.idxOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w13.emeErrOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w13.closedErrs.join(',')").second)
                .toEqual("InvalidStateError,InvalidStateError,InvalidStateError,InvalidStateError,InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__w13.trErrs.join(',')").second)
                .toEqual("IndexSizeError,IndexSizeError")
            expect(runtime.evaluateJavaScript("window.__w13.updErrs.join(',')").second)
                .toEqual("InvalidStateError,InvalidStateError,InvalidStateError,InvalidStateError,InvalidStateError,InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__w13.remErrs.join(',')").second)
                .toEqual("NotFoundError,InvalidStateError,InvalidStateError,InvalidStateError")

            // FEATURE_MEDIA disabled -> MediaSource.isTypeSupported is false & new MediaSource() throws NotSupportedError
            val offRt = w13CreateRuntime(
                capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to false)
            )
            try {
                offRt.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://media-w13-off.test/")
                expect(offRt.evaluateJavaScript("typeof MediaSource").second).toEqual("function")
                expect(offRt.evaluateJavaScript("String(MediaSource.isTypeSupported('video/mp4; codecs=\"avc1.42E01E\"'))").second)
                    .toEqual("false")
                val errName = offRt.evaluateJavaScript(
                    "(function(){ try { new MediaSource(); return ''; } catch(e) { return e.name || String(e); } })()"
                ).second
                expect(errName).toEqual("NotSupportedError")
            } finally {
                offRt.dispose()
            }

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebMediaElementController object-fit cover and cached posterImage", timeoutMs = 15_000L) {
        val posterBuf = ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
            for (y in 0 until 4) for (x in 0 until 4) setPixel(x, y, RgbaColor.BLUE)
        }
        val posterBytes = LibPngCodec.encode(posterBuf)
        val posterDataUrl = "data:image/png;base64," + KNodeBuffer.wrap(posterBytes).toString(KNodeBufferEncoding.BASE64)

        val jsErrors = ArrayList<String>()
        val runtime = w13CreateRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="vcov" object-fit="cover" poster="$posterDataUrl"></video>
                </body></html>
                """.trimIndent(),
                "https://media-w13-el.test/index.html"
            )
            val doc = runtime.engine.document
            val vcov = doc.getElementById("vcov")!!
            val impl = WebMediaElementController.ensureVideoPlayerImpl(vcov, runtime.engine)
            WebMediaElementController.syncVideoObjectFit(vcov, runtime.engine, impl)
            expect(impl.getResizeMode()).toEqual(VideoResizeMode.FILL)
            WebMediaElementController.syncVideoPoster(vcov, runtime.engine, impl)
            expect(impl.posterImage != null).toBe(true)
            impl.posterImage = null
            WebMediaElementController.syncVideoPoster(vcov, runtime.engine, impl)
            expect(impl.posterImage != null).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
