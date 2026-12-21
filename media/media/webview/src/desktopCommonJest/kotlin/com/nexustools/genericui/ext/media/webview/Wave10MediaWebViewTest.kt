package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private class TrackingWave10VideoPlayer : MediaHeadlessBufferPlayer() {
    val setSourceCalls = ArrayList<String>()
    var simulatedPlaying: Boolean = false
    var simulatedCurrentTimeSec: Double = 0.0
    private var capturedEndedListener: (() -> Unit)? = null

    override fun setSource(url: String, options: MediaSourceOptions) {
        setSourceCalls.add(url)
        simulatedPlaying = false
        simulatedCurrentTimeSec = options.seekOffsetSeconds.coerceAtLeast(0.0)
        super.setSource(url, options)
    }

    override fun play() {
        simulatedPlaying = true
    }

    override fun pause() {
        simulatedPlaying = false
    }

    override fun stop() {
        simulatedPlaying = false
        simulatedCurrentTimeSec = 0.0
    }

    override fun seekTo(seconds: Double) {
        simulatedCurrentTimeSec = seconds.coerceAtLeast(0.0)
    }

    override fun isPlaying(): Boolean = simulatedPlaying
    override fun getCurrentTimeSeconds(): Double = simulatedCurrentTimeSec
    override val videoFrameVersion: Long get() = 1L

    override fun setOnEnded(listener: (() -> Unit)?) {
        capturedEndedListener = listener
        super.setOnEnded(listener)
    }

    fun triggerEnded() {
        simulatedPlaying = false
        capturedEndedListener?.invoke()
    }
}

private fun w10Concat(vararg parts: ByteArray): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var pos = 0
    for (p in parts) {
        p.copyInto(out, pos)
        pos += p.size
    }
    return out
}

private fun w10Mp4Box(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    val len = out.size
    out[0] = ((len ushr 24) and 0xFF).toByte()
    out[1] = ((len ushr 16) and 0xFF).toByte()
    out[2] = ((len ushr 8) and 0xFF).toByte()
    out[3] = (len and 0xFF).toByte()
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w10Mp4Box64(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(16 + payload.size)
    val len = out.size.toLong()
    out[3] = 1
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    for (i in 0 until 8) out[8 + i] = ((len ushr ((7 - i) * 8)) and 0xFFL).toByte()
    payload.copyInto(out, 16)
    return out
}

private fun w10Mp4BoxToEnd(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w10Be32(v: Int): ByteArray = byteArrayOf(
    ((v ushr 24) and 0xFF).toByte(),
    ((v ushr 16) and 0xFF).toByte(),
    ((v ushr 8) and 0xFF).toByte(),
    (v and 0xFF).toByte()
)

private fun w10EbmlVint(len: Int): ByteArray = when {
    len < 0x7F -> byteArrayOf((0x80 or len).toByte())
    len < 0x3FFF -> byteArrayOf((0x40 or (len ushr 8)).toByte(), (len and 0xFF).toByte())
    else -> byteArrayOf(
        (0x10 or (len ushr 24)).toByte(),
        ((len ushr 16) and 0xFF).toByte(),
        ((len ushr 8) and 0xFF).toByte(),
        (len and 0xFF).toByte()
    )
}

private fun w10Ebml(id: ByteArray, payload: ByteArray, explicitSize: ByteArray? = null): ByteArray =
    w10Concat(id, explicitSize ?: w10EbmlVint(payload.size), payload)

private fun w10BeUint(value: Long, bytes: Int): ByteArray = ByteArray(bytes) { i ->
    ((value ushr ((bytes - 1 - i) * 8)) and 0xFFL).toByte()
}

private fun w10BuildWavDataUrl(): String {
    val pcmBytes = 8 * 2
    val header = ByteArray(44 + pcmBytes)
    "RIFF".encodeToByteArray().copyInto(header, 0)
    val riffSize = 36 + pcmBytes
    header[4] = (riffSize and 0xFF).toByte()
    header[5] = ((riffSize ushr 8) and 0xFF).toByte()
    "WAVEfmt ".encodeToByteArray().copyInto(header, 8)
    header[16] = 16
    header[20] = 1
    header[22] = 1
    header[24] = (8000 and 0xFF).toByte()
    header[25] = ((8000 ushr 8) and 0xFF).toByte()
    header[28] = (16000 and 0xFF).toByte()
    header[29] = ((16000 ushr 8) and 0xFF).toByte()
    header[32] = 2
    header[34] = 16
    "data".encodeToByteArray().copyInto(header, 36)
    header[40] = pcmBytes.toByte()
    @OptIn(ExperimentalEncodingApi::class)
    val b64 = Base64.encode(header)
    return "data:audio/wav;base64,$b64"
}

private fun w10BuildWebmInit(knownSegSize: Boolean = false): Pair<ByteArray, ByteArray> {
    val ebml = w10Ebml(
        byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
        w10Concat(
            w10Ebml(byteArrayOf(0x42, 0x86.toByte()), byteArrayOf(0x01)),
            w10Ebml(byteArrayOf(0x42, 0x82.toByte()), "webm".encodeToByteArray())
        )
    )
    // Info with TimecodeScale and 2-byte Duration (exercises invalid/else length branch in parseWebmInfo)
    val info = w10Ebml(
        byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
        w10Concat(
            w10Ebml(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), w10BeUint(1_000_000L, 4)),
            w10Ebml(byteArrayOf(0x44, 0x89.toByte()), byteArrayOf(0x00, 0x10))
        )
    )
    val tracks = w10Ebml(
        byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B),
        w10Ebml(
            byteArrayOf(0xAE.toByte()),
            w10Concat(
                w10Ebml(byteArrayOf(0xD7.toByte()), byteArrayOf(0x01)),
                w10Ebml(byteArrayOf(0x83.toByte()), byteArrayOf(0x01)),
                w10Ebml(byteArrayOf(0x86.toByte()), "V_VP9".encodeToByteArray())
            )
        )
    )
    val unknownVint = byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    val segBody = w10Concat(info, tracks)
    val seg = w10Ebml(
        byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67),
        segBody,
        explicitSize = if (knownSegSize) null else unknownVint
    )
    return ebml to seg
}

private fun w10BuildWebmCluster(timecodeMs: Long, withBlockGroupAndUnknown: Boolean = false): ByteArray {
    val tcElem = w10Ebml(byteArrayOf(0xE7.toByte()), w10BeUint(timecodeMs, 2))
    fun sblock(rel: Int) = w10Ebml(
        byteArrayOf(0xA3.toByte()),
        byteArrayOf(0x81.toByte(), ((rel ushr 8) and 0xFF).toByte(), (rel and 0xFF).toByte(), 0x80.toByte(), 0x11, 0x22)
    )
    val payload = if (withBlockGroupAndUnknown) {
        val dummyChild = w10Ebml(byteArrayOf(0xFB.toByte()), byteArrayOf(0x01))
        val blockChild = w10Ebml(byteArrayOf(0xA1.toByte()), byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte(), 0x33))
        val bg = w10Ebml(byteArrayOf(0xA0.toByte()), w10Concat(dummyChild, blockChild))
        w10Concat(tcElem, bg)
    } else {
        w10Concat(tcElem, sblock(0), sblock(2000))
    }
    val unknownVint = byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    return w10Ebml(
        byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75),
        payload,
        explicitSize = if (withBlockGroupAndUnknown) unknownVint else null
    )
}

private fun createW10MediaRuntime(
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
val wave10MediaWebViewSuite: JestSuiteNode = jestSuite("Wave10MediaWebViewTest") {

    it("covers MSE validation errors, progressive MP4, box64/size0, WebM BlockGroup/unknown-size, EME fallbacks, and WebAudio defaults", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW10MediaRuntime(jsErrors = jsErrors)
        try {
            val wavDataUrl = w10BuildWavDataUrl()

            // Progressive MP4 (moov+mvhd+tkhd+mdhd+mvex(mehd v0+trex)+mdat without moof, plus 64-bit box and size32==0 box)
            val mvhd = ByteArray(20)
            w10Be32(1000).copyInto(mvhd, 12)
            w10Be32(3000).copyInto(mvhd, 16)
            val tkhd = ByteArray(24)
            w10Be32(1).copyInto(tkhd, 12)
            val mdhd = ByteArray(20)
            w10Be32(1000).copyInto(mdhd, 12)
            val hdlr = ByteArray(12).apply { "vide".encodeToByteArray().copyInto(this, 8) }
            val mdia = w10Mp4Box("mdia", w10Concat(w10Mp4Box("mdhd", mdhd), w10Mp4Box("hdlr", hdlr)))
            val trak = w10Mp4Box("trak", w10Concat(w10Mp4Box("tkhd", tkhd), mdia))
            val mehdV0 = w10Mp4Box("mehd", w10Concat(byteArrayOf(0, 0, 0, 0), w10Be32(4000)))
            val trexData = ByteArray(24)
            w10Be32(1).copyInto(trexData, 4)
            w10Be32(100).copyInto(trexData, 12)
            val trex = w10Mp4Box("trex", trexData)
            val mvex = w10Mp4Box("mvex", w10Concat(mehdV0, trex))
            val moov = w10Mp4Box64("moov", w10Concat(w10Mp4Box("mvhd", mvhd), trak, mvex))
            val mdat = w10Mp4BoxToEnd("mdat", byteArrayOf(1, 2, 3, 4))
            val progMp4Literal = w10Concat(moov, mdat).joinToString(",") { (it.toInt() and 0xFF).toString() }

            // WebM with known-size Segment + BlockGroup unknown-size Cluster
            val (ebml, knownSeg) = w10BuildWebmInit(knownSegSize = true)
            val bgCluster = w10BuildWebmCluster(timecodeMs = 100L, withBlockGroupAndUnknown = true)
            val webmKnownSegLiteral = w10Concat(ebml, knownSeg, bgCluster).joinToString(",") { (it.toInt() and 0xFF).toString() }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="v" width="320" height="180">
                    <track kind="subtitles" src="subs.vtt">
                  </video>
                  <audio id="a" src="$wavDataUrl"></audio>
                  <script>
                    window.__w10m = { errs: [], namesOk: false, emeErrs: [] };
                    function catchName(fn) {
                      try { fn(); return ''; } catch(e) { return e && e.name ? e.name : String(e); }
                    }

                    // Names & call-without-new coverage
                    HTMLMediaElement();
                    MediaKeySystemAccess();
                    window.__w10m.namesOk = [
                      Audio.name === 'Audio',
                      AudioContext.name === 'AudioContext',
                      OfflineAudioContext.name === 'OfflineAudioContext',
                      HTMLMediaElement.name === 'HTMLMediaElement',
                      TimeRanges.name === 'TimeRanges',
                      MediaSource.name === 'MediaSource',
                      SourceBuffer.name === 'SourceBuffer',
                      SourceBufferList.name === 'SourceBufferList',
                      TrackEvent.name === 'TrackEvent',
                      MediaEncryptedEvent.name === 'MediaEncryptedEvent',
                      MediaKeyMessageEvent.name === 'MediaKeyMessageEvent',
                      MediaKeySystemAccess.name === 'MediaKeySystemAccess',
                      document.getElementById('v').play.name === 'play'
                    ].every(Boolean);

                    // Track & boolean attributes + audio WAV duration + bad URL catch
                    var v = document.getElementById('v');
                    v.loop = false;
                    v.muted = false;
                    var trk = document.querySelector('track');
                    window.__w10m.trackSrc = trk ? trk.src : '';
                    var a = document.getElementById('a');
                    window.__w10m.audioDur = a.duration;
                    var aBad = new Audio('http://[::bad');
                    window.__w10m.badSrc = aBad.currentSrc;

                    // Deleted global Event + ArrayBuffer fallbacks for TrackEvent, MediaEncryptedEvent, MediaKeyMessageEvent
                    var savedEvt = globalThis.Event;
                    var savedAB = globalThis.ArrayBuffer;
                    delete globalThis.Event;
                    delete globalThis.ArrayBuffer;
                    var te = new TrackEvent('addtrack', {});
                    var mee = new MediaEncryptedEvent('encrypted', {});
                    var mkme = new MediaKeyMessageEvent('message', {});
                    globalThis.Event = savedEvt;
                    globalThis.ArrayBuffer = savedAB;
                    window.__w10m.fallbackEvts = (te.type === 'addtrack' && mee.type === 'encrypted' && mkme.message.byteLength === 0);

                    // Web Audio error guard
                    var ctx = new AudioContext();
                    window.__w10m.mesErr = catchName(function() { ctx.createMediaElementSource({}); });

                    // MSE error branches (closed / updating / not found / OOB TimeRanges)
                    var msClosed = new MediaSource();
                    window.__w10m.errs.push(catchName(function() { msClosed.duration = 2; }));
                    window.__w10m.errs.push(catchName(function() { msClosed.addSourceBuffer('video/mp4'); }));
                    window.__w10m.errs.push(catchName(function() { msClosed.endOfStream(); }));
                    window.__w10m.errs.push(catchName(function() { msClosed.setLiveSeekableRange(0, 1); }));
                    window.__w10m.errs.push(catchName(function() { msClosed.clearLiveSeekableRange(); }));
                    window.__w10m.errs.push(catchName(function() { v.buffered.start(99); }));
                    window.__w10m.errs.push(catchName(function() { v.buffered.end(99); }));

                    var ms = new MediaSource();
                    v.src = URL.createObjectURL(ms);
                    ms.addEventListener('sourceopen', function() {
                      window.__w10m.errs.push(catchName(function() { ms.removeSourceBuffer({}); }));
                      var sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                      var sbByStrIdx = ms.sourceBuffers['0'];
                      var vtByStrIdx = v.videoTracks['0'];
                      var atByStrIdx = v.audioTracks['0'];
                      window.__w10m.idxAccess = (sbByStrIdx === sb) + '|' + (vtByStrIdx === undefined || vtByStrIdx !== null) + '|' + (atByStrIdx === undefined || atByStrIdx !== null);

                      sb.appendBuffer(new Uint8Array([$progMp4Literal]));
                      // While updating: duration, endOfStream, mode, timestampOffset, appendBuffer, remove all throw InvalidStateError
                      window.__w10m.errs.push(catchName(function() { ms.duration = 1; }));
                      window.__w10m.errs.push(catchName(function() { ms.endOfStream(); }));
                      window.__w10m.errs.push(catchName(function() { sb.mode = 'sequence'; }));
                      window.__w10m.errs.push(catchName(function() { sb.timestampOffset = 1; }));
                      window.__w10m.errs.push(catchName(function() { sb.appendBuffer(new Uint8Array([1])); }));
                      window.__w10m.errs.push(catchName(function() { sb.remove(0, 1); }));

                      sb.onupdateend = function() {
                        if (!window.__w10m.removed) {
                          window.__w10m.removed = true;
                          var vtAfter = v.videoTracks['0'];
                          window.__w10m.hasVtAfter = !!vtAfter;
                          ms.removeSourceBuffer(sb);
                          window.__w10m.errs.push(catchName(function() { sb.appendBuffer(new Uint8Array([1])); }));
                          window.__w10m.errs.push(catchName(function() { sb.remove(0, 1); }));
                          window.__w10m.errs.push(catchName(function() { sb.abort(); }));

                          // Second SourceBuffer with WebM known-size Segment & unknown-size BlockGroup Cluster
                          var sbWebm = ms.addSourceBuffer('video/webm; codecs="vp9"');
                          sbWebm.appendBuffer(new Uint8Array([$webmKnownSegLiteral]));
                          sbWebm.onupdateend = function() {
                            ms.endOfStream();
                            window.__w10m.webmDone = true;
                          };
                        }
                      };
                    });

                    function strToU8(s) {
                      var u = new Uint8Array(s.length);
                      for (var i = 0; i < s.length; i++) u[i] = s.charCodeAt(i);
                      return u;
                    }
                    // EME array-like config object & JWK error paths
                    var arrayLikeCfg = {
                      length: 1,
                      '0': {
                        initDataTypes: ['cenc'],
                        videoCapabilities: { length: 1, '0': { contentType: 'video/mp4; codecs="avc1.42E01E"' } }
                      }
                    };
                    navigator.requestMediaKeySystemAccess('org.w3.clearkey', arrayLikeCfg).then(function(acc) {
                      return acc.createMediaKeys();
                    }).then(function(keys) {
                      var sess = keys.createSession();
                      var ab = new ArrayBuffer(4);
                      return sess.generateRequest('keyids', { buffer: ab, byteOffset: 1 }).then(function() {
                        return sess.update(strToU8(JSON.stringify({ keys: [undefined] }))).catch(function(e1) {
                          window.__w10m.emeErrs.push('u1:' + e1.name);
                          return sess.update(strToU8(JSON.stringify({ keys: [{ kty: 'oct', k: '', kid: '' }] }))).catch(function(e2) {
                            window.__w10m.emeErrs.push('u2:' + e2.name);
                            var savedJson = globalThis.JSON;
                            delete globalThis.JSON;
                            return sess.update(new Uint8Array([123, 125])).catch(function(e3) {
                              globalThis.JSON = savedJson;
                              window.__w10m.emeErrs.push('u3:' + e3.name);
                            });
                          });
                        });
                      });
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://media-w10.test/index.html"
            )
            repeat(20) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("String(window.__w10m.namesOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w10m.trackSrc").second).toEqual("https://media-w10.test/subs.vtt")
            expect(runtime.evaluateJavaScript("Number(window.__w10m.audioDur) > 0").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w10m.fallbackEvts)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w10m.webmDone)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w10m.errs.length").second).toEqual("17")
            expect(runtime.evaluateJavaScript("String(window.__w10m.hasVtAfter)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w10m.emeErrs.join(',')").second?.contains("u3:")).toBe(true)

            // WebAudioEngine default-arg methods
            val eng = WebAudioEngine()
            val osc = eng.createOscillator()
            osc.start()
            osc.stop()
            val bsrc = eng.createBufferSource()
            bsrc.start()
            eng.pumpSamples()
            eng.disposeAll()

            // Disabled FEATURE_MEDIA capability branch on new MediaSource()
            val disRuntime = createW10MediaRuntime(
                capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to false)
            )
            try {
                disRuntime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://media-w10-off.test/")
                val errName = disRuntime.evaluateJavaScript(
                    "(function(){ try { new MediaSource(); return ''; } catch(e){ return e.name; } })()"
                ).second
                expect(errName).toEqual("NotSupportedError")
            } finally {
                disRuntime.dispose()
            }

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers handlePlayerSeek across WebM slice boundaries and post-endOfStream handlePlayerPlaybackFinished", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW10MediaRuntime(jsErrors = jsErrors)
        val fakeDelegate = TrackingWave10VideoPlayer()
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body><div id='slot'></div></body></html>", "https://w10-seek.test/")
            val doc = runtime.engine.document
            val slot = doc.getElementById("slot")!!
            val videoEl = doc.createElement("video").apply { setAttribute("id", "v") }
            slot.appendChild(videoEl)
            val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
            runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)

            val (ebml, seg) = w10BuildWebmInit(knownSegSize = false)
            val initBytes = w10Concat(ebml, seg)
            val c1 = w10BuildWebmCluster(timecodeMs = 0L)
            val c2 = w10BuildWebmCluster(timecodeMs = 60_000L)
            val c3 = w10BuildWebmCluster(timecodeMs = 65_000L)
            val initLit = w10Concat(initBytes, c1).joinToString(",") { (it.toInt() and 0xFF).toString() }
            val moreLit = w10Concat(c2, c3).joinToString(",") { (it.toInt() and 0xFF).toString() }

            runtime.evaluateJavaScript(
                """
                var v = document.getElementById('v');
                var ms = new MediaSource();
                window.__ms = ms;
                v.src = URL.createObjectURL(ms);
                ms.addEventListener('sourceopen', function() {
                  var sb = ms.addSourceBuffer('video/webm; codecs="vp9"');
                  window.__sb = sb;
                  v.play();
                  sb.appendBuffer(new Uint8Array([$initLit]));
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(fakeDelegate.setSourceCalls.size).toEqual(1)

            // Append c2+c3 and trigger refeed at 60s so fedTimelineOffsetSec = 60.0
            runtime.evaluateJavaScript("window.__sb.appendBuffer(new Uint8Array([$moreLit]));")
            fakeDelegate.simulatedCurrentTimeSec = 60.0
            fakeDelegate.triggerEnded()
            runtime.stepPeriodicTick(16f)
            expect(fakeDelegate.setSourceCalls.size).toEqual(2)

            // Seek inside current slice (>= 60.0) -> hits handlePlayerSeek slice-local offset branch
            runtime.evaluateJavaScript("document.getElementById('v').currentTime = 61.5;")
            // Seek before current slice (< 60.0) -> hits handlePlayerSeek full refeed branch
            runtime.evaluateJavaScript("document.getElementById('v').currentTime = 1.0;")
            expect(fakeDelegate.setSourceCalls.size).toEqual(3)

            // endOfStream() then triggerEnded() -> hits handlePlayerPlaybackFinished readyState != 'open' branch
            runtime.evaluateJavaScript("window.__ms.endOfStream();")
            fakeDelegate.triggerEnded()
            runtime.stepPeriodicTick(16f)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
