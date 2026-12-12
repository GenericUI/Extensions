package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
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

private class W12TrackingVideoPlayer : MediaHeadlessBufferPlayer() {
    val setSourceCalls = ArrayList<String>()
    var simulatedPlaying = false
    var simulatedTimeSec = 0.0
    var simulatedDuration = 12.0
    private var capturedEnded: (() -> Unit)? = null

    override fun setSource(url: String, options: MediaSourceOptions) {
        setSourceCalls.add(url)
        simulatedPlaying = false
        simulatedTimeSec = options.seekOffsetSeconds.coerceAtLeast(0.0)
        super.setSource(url, options)
    }

    override fun play() { simulatedPlaying = true }
    override fun pause() { simulatedPlaying = false }
    override fun stop() { simulatedPlaying = false; simulatedTimeSec = 0.0 }
    override fun seekTo(seconds: Double) { simulatedTimeSec = seconds.coerceAtLeast(0.0) }
    override fun isPlaying(): Boolean = simulatedPlaying
    override fun getCurrentTimeSeconds(): Double = simulatedTimeSec
    override fun getDurationSeconds(): Double = simulatedDuration
    override val videoFrameVersion: Long get() = 1L

    override fun setOnEnded(listener: (() -> Unit)?) {
        capturedEnded = listener
        super.setOnEnded(listener)
    }

    fun triggerEnded() {
        simulatedPlaying = false
        capturedEnded?.invoke()
    }
}

private fun w12Concat(vararg parts: ByteArray): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var pos = 0
    for (p in parts) {
        p.copyInto(out, pos)
        pos += p.size
    }
    return out
}

private fun w12Be32(v: Int): ByteArray = byteArrayOf(
    ((v ushr 24) and 0xFF).toByte(),
    ((v ushr 16) and 0xFF).toByte(),
    ((v ushr 8) and 0xFF).toByte(),
    (v and 0xFF).toByte()
)

private fun w12Be64(v: Long): ByteArray = ByteArray(8) { i ->
    ((v ushr ((7 - i) * 8)) and 0xFFL).toByte()
}

private fun w12Mp4Box(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    w12Be32(out.size).copyInto(out, 0)
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w12EbmlVint(len: Int): ByteArray = when {
    len < 0x7F -> byteArrayOf((0x80 or len).toByte())
    len < 0x3FFF -> byteArrayOf((0x40 or (len ushr 8)).toByte(), (len and 0xFF).toByte())
    else -> byteArrayOf(
        (0x10 or (len ushr 24)).toByte(),
        ((len ushr 16) and 0xFF).toByte(),
        ((len ushr 8) and 0xFF).toByte(),
        (len and 0xFF).toByte()
    )
}

private fun w12Ebml(id: ByteArray, payload: ByteArray): ByteArray =
    w12Concat(id, w12EbmlVint(payload.size), payload)

private fun w12BuildWavBytes(): ByteArray {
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

private fun w12BuildWavDataUrl(): String {
    val bytes = w12BuildWavBytes()
    val b64 = KNodeBuffer.wrap(bytes).toString(KNodeBufferEncoding.BASE64)
    return "data:audio/wav;base64,$b64"
}

private fun w12BuildMp4V1InitAndFragments(): Pair<ByteArray, ByteArray> {
    // Version-1 mvhd, tkhd, mdhd (with ISO-639-2 'eng'), hdlr with name, mehd v1, sidx v1, traf (baseDataOffset+sampleDescIndex+defDur) + mdat-before-moof
    val mvhd = ByteArray(32).apply {
        this[0] = 1
        w12Be32(1000).copyInto(this, 20)
        w12Be64(5000L).copyInto(this, 24)
    }
    val tkhd = ByteArray(28).apply {
        this[0] = 1
        w12Be32(2).copyInto(this, 20)
    }
    // 'eng' -> ('e'-0x60)=5, ('n'-0x60)=14, ('g'-0x60)=7 -> (5<<10)|(14<<5)|7 = 5120+448+7 = 5575 = 0x15C7
    val mdhd = ByteArray(36).apply {
        this[0] = 1
        w12Be32(1000).copyInto(this, 20)
        this[32] = 0x15
        this[33] = 0xC7.toByte()
    }
    val hdlr = ByteArray(34).apply {
        "soun".encodeToByteArray().copyInto(this, 8)
        "AudioMain\u0000".encodeToByteArray().copyInto(this, 24)
    }
    val mdia = w12Mp4Box("mdia", w12Concat(w12Mp4Box("mdhd", mdhd), w12Mp4Box("hdlr", hdlr)))
    val trak = w12Mp4Box("trak", w12Concat(w12Mp4Box("tkhd", tkhd), mdia))
    val mehdV1 = w12Mp4Box("mehd", w12Concat(byteArrayOf(1, 0, 0, 0), w12Be64(6000L)))
    val mvex = w12Mp4Box("mvex", mehdV1)
    // pssh v1 with 1 KID (16 bytes)
    val psshPayload = ByteArray(48).apply {
        this[0] = 1
        w12Be32(1).copyInto(this, 20)
        for (i in 0 until 16) this[24 + i] = (i + 1).toByte()
    }
    val pssh = w12Mp4Box("pssh", psshPayload)
    val moov = w12Mp4Box("moov", w12Concat(w12Mp4Box("mvhd", mvhd), trak, mvex, pssh))

    // sidx v1 (1 entry)
    val sidxPayload = ByteArray(44).apply {
        this[0] = 1
        w12Be32(1000).copyInto(this, 8)
        w12Be64(0L).copyInto(this, 12)
        w12Be64(0L).copyInto(this, 20)
        this[31] = 1 // refCount = 1
        w12Be32(2000).copyInto(this, 36) // subsegment duration
    }
    val sidx = w12Mp4Box("sidx", sidxPayload)

    // mdat before moof -> tests pendingMdatForSegment + moof completing segment
    val mdat = w12Mp4Box("mdat", byteArrayOf(1, 2, 3, 4))
    // tfhd flags = 0x01 | 0x02 | 0x08 (baseDataOffset + sampleDescIdx + defaultSampleDuration)
    val tfhd = ByteArray(24).apply {
        this[3] = 0x0B
        w12Be32(2).copyInto(this, 4)
        w12Be32(500).copyInto(this, 20)
    }
    val tfdt = ByteArray(8).apply { w12Be32(0).copyInto(this, 4) }
    val trun = ByteArray(8).apply { w12Be32(2).copyInto(this, 4) }
    val traf = w12Mp4Box("traf", w12Concat(w12Mp4Box("tfhd", tfhd), w12Mp4Box("tfdt", tfdt), w12Mp4Box("trun", trun)))
    val moof = w12Mp4Box("moof", traf)
    return moov to w12Concat(sidx, mdat, moof)
}

private fun createW12MediaRuntime(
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
val wave12MediaWebViewSuite: JestSuiteNode = jestSuite("Wave12MediaWebView") {

    it("covers NjsMediaSourceBridge SourceBuffer props/errors/remove/abort/TimeRanges/MP4-v1/WebM-audio and EME KeyStatusMap", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW12MediaRuntime(jsErrors = jsErrors)
        try {
            val wavBytes = w12BuildWavBytes()
            val wavLit = wavBytes.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val wavUrl = w12BuildWavDataUrl()
            val (mp4Init, mp4Seg) = w12BuildMp4V1InitAndFragments()
            val mp4InitLit = mp4Init.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val mp4SegLit = mp4Seg.joinToString(",") { (it.toInt() and 0xFF).toString() }

            // WebM with audio track + language + empty codecId + Cues/Tags/Chapters elements
            val ebml = w12Ebml(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), w12Ebml(byteArrayOf(0x42, 0x82.toByte()), "webm".encodeToByteArray()))
            val info = w12Ebml(
                byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
                w12Concat(
                    w12Ebml(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), byteArrayOf(0x0F, 0x42, 0x40)),
                    w12Ebml(byteArrayOf(0x44, 0x89.toByte()), byteArrayOf(0x40, 0x8F.toByte(), 0x40, 0x00))
                )
            )
            val audioTrackEntry = w12Ebml(
                byteArrayOf(0xAE.toByte()),
                w12Concat(
                    w12Ebml(byteArrayOf(0xD7.toByte()), byteArrayOf(0x02)),
                    w12Ebml(byteArrayOf(0x83.toByte()), byteArrayOf(0x02)),
                    w12Ebml(byteArrayOf(0x22, 0xB5.toByte(), 0x9C.toByte()), "eng".encodeToByteArray())
                )
            )
            val tracks = w12Ebml(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), audioTrackEntry)
            val cues = w12Ebml(byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B), byteArrayOf(0x01))
            val tags = w12Ebml(byteArrayOf(0x12, 0x54, 0xC3.toByte(), 0x67), byteArrayOf(0x01))
            val chapters = w12Ebml(byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70), byteArrayOf(0x01))
            val tc = w12Ebml(byteArrayOf(0xE7.toByte()), byteArrayOf(0x00, 0x00))
            val sb1 = w12Ebml(byteArrayOf(0xA3.toByte()), byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte(), 0x11))
            val cluster = w12Ebml(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), w12Concat(tc, sb1))
            val seg = w12Ebml(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), w12Concat(info, tracks, cues, tags, chapters, cluster))
            val webmAudioLit = w12Concat(ebml, seg).joinToString(",") { (it.toInt() and 0xFF).toString() }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="v" width="320" height="180" style="object-fit: cover;">
                    <track kind="captions" label="CC" srclang="en" src="cc.vtt">
                  </video>
                  <audio id="a" src="$wavUrl"></audio>
                  <script>
                    window.__w12 = { errs: [], ksOk: false, trackOk: false, audioOk: false, mseOk: false };
                    function catchErr(fn) { try { fn(); return ''; } catch(e) { return e.name || String(e); } }

                    var v = document.getElementById('v');
                    var trk = document.querySelector('track');
                    trk.kind = 'captions';
                    trk.track.mode = 'showing';
                    trk.track.mode = 'hidden';
                    window.__w12.trackOk = (trk.kind === 'captions' && trk.track.label === 'CC' && trk.track.language === 'en' && trk.track.mode === 'hidden' && HTMLTrackElement.NONE === 0);

                    // AudioContext createBuffer / decodeAudioData / AudioBufferSourceNode
                    var ac = new AudioContext();
                    var ab = ac.createBuffer();
                    var bsrc = ac.createBufferSource();
                    bsrc.buffer = ab;
                    bsrc.loop = true;
                    var gotBuf = bsrc.buffer;
                    bsrc.start(0);
                    var wavAb = new Uint8Array([$wavLit]).buffer;
                    ac.decodeAudioData(wavAb).then(function(dec) {
                      var ch0 = dec.getChannelData(0);
                      window.__w12.audioOk = (ab.numberOfChannels >= 1 && bsrc.loop === true && dec.length > 0 && ch0.length > 0);
                    });

                    // URL.createObjectURL fallback for non-MediaSource + revokeObjectURL
                    var otherUrl = URL.createObjectURL({});
                    URL.revokeObjectURL('blob:mediasource/missing');

                    // MediaSource lifecycle, props, activeSourceBuffers, errors, remove, abort, endOfStream('network')
                    var ms = new MediaSource();
                    window.__w12.errs.push(catchErr(function() { ms.endOfStream('invalid'); }));
                    v.src = URL.createObjectURL(ms);
                    ms.addEventListener('sourceopen', function() {
                      ms.duration = 20;
                      var dGet = ms.duration;
                      var rsGet = ms.readyState;
                      var asb = ms.activeSourceBuffers;
                      ms.setLiveSeekableRange(0, 10);
                      ms.clearLiveSeekableRange();
                      window.__w12.errs.push(catchErr(function() { ms.setLiveSeekableRange(-1, 5); }));
                      window.__w12.errs.push(catchErr(function() { ms.addSourceBuffer(''); }));
                      window.__w12.errs.push(catchErr(function() { ms.addSourceBuffer('video/x-unknown-codec'); }));

                      var sbMp4 = ms.addSourceBuffer('video/mp4; codecs="mp4a.40.2"');
                      var sbMode = sbMp4.mode;
                      sbMp4.mode = 'sequence';
                      var tsOff = sbMp4.timestampOffset;
                      sbMp4.timestampOffset = 0.5;
                      var aws = sbMp4.appendWindowStart;
                      var awe = sbMp4.appendWindowEnd;
                      sbMp4.appendWindowStart = 0.1;
                      sbMp4.appendWindowEnd = 50.0;
                      window.__w12.errs.push(catchErr(function() { sbMp4.mode = 'bad'; }));
                      window.__w12.errs.push(catchErr(function() { sbMp4.timestampOffset = NaN; }));
                      window.__w12.errs.push(catchErr(function() { sbMp4.appendWindowStart = -1; }));
                      window.__w12.errs.push(catchErr(function() { sbMp4.appendWindowEnd = 0; }));
                      window.__w12.errs.push(catchErr(function() { sbMp4.appendBuffer('bad'); }));
                      window.__w12.errs.push(catchErr(function() { sbMp4.remove(5, 1); }));

                      // Uint8ClampedArray & plain Array fallback in extractByteArray
                      sbMp4.appendBuffer(new Uint8ClampedArray([$mp4InitLit]));
                      sbMp4.onupdateend = function() {
                        if (!window.__w12.step2) {
                          window.__w12.step2 = true;
                          sbMp4.appendBuffer([$mp4SegLit]);
                        } else if (!window.__w12.step3) {
                          window.__w12.step3 = true;
                          var br = sbMp4.buffered;
                          var bLen = br.length;
                          if (bLen > 0) { br.start(0); br.end(0); }
                          sbMp4.remove(0, 0.5);
                        } else if (!window.__w12.step4) {
                          window.__w12.step4 = true;
                          var sbWebm = ms.addSourceBuffer('audio/webm; codecs="opus"');
                          sbWebm.appendBuffer(new Uint8Array([$webmAudioLit]));
                          sbWebm.onupdateend = function() {
                            // Iterate audioTracks + videoTracks + getTrackById + selected switch
                            for (var at of v.audioTracks) { v.audioTracks.getTrackById(at.id); }
                            for (var vt of v.videoTracks) { vt.selected = true; v.videoTracks.getTrackById(vt.id); }
                            ms.endOfStream('network');
                            window.__w12.mseOk = (ms.readyState === 'ended' && dGet === 20 && rsGet === 'open' && asb.length >= 1 && sbMode === 'segments' && tsOff === 0 && aws === 0 && awe > 1000);
                          };
                        }
                      };
                    });

                    // EME KeyStatusMap full API + setServerCertificate + cenc/webm generateRequest
                    function s2u(s) { var u = new Uint8Array(s.length); for (var i=0;i<s.length;i++) u[i]=s.charCodeAt(i); return u; }
                    navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{
                      label: 'ck',
                      initDataTypes: ['cenc', 'keyids', 'webm'],
                      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }],
                      videoCapabilities: [{ contentType: 'video/mp4; codecs="avc1.42E01E"' }]
                    }]).then(function(acc) {
                      return acc.createMediaKeys();
                    }).then(function(mk) {
                      return v.setMediaKeys(mk).then(function() {
                        return mk.setServerCertificate(new Uint8Array([1, 2, 3])).then(function(certOk) {
                          var s = mk.createSession('temporary');
                          var exp = s.expiration;
                          var cls = s.closed;
                          return s.generateRequest('webm', new Uint8Array(16)).then(function() {
                            var kidB64 = 'AQIDBAUGBwgJCgsMDQ4PEA';
                            var jwk = JSON.stringify({ keys: [{ kty: 'oct', k: kidB64, kid: kidB64 }] });
                            return s.update(s2u(jwk)).then(function() {
                              var ks = s.keyStatuses;
                              var rawKid = new Uint8Array([1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16]);
                              var hasK = ks.has(rawKid);
                              var getK = ks.get(rawKid);
                              var feCount = 0;
                              ks.forEach(function() { feCount++; });
                              var keysArr = Array.from(ks.keys());
                              var entArr = Array.from(ks.entries());
                              window.__w12.ksOk = (certOk === true && hasK === true && getK === 'usable' && feCount === 1 && keysArr.length === 1 && entArr.length === 1 && isNaN(exp) && !!cls);
                              return s.close();
                            });
                          });
                        });
                      });
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://media-w12.test/index.html"
            )
            repeat(30) { runtime.stepPeriodicTick(10f) }

            expect(runtime.evaluateJavaScript("String(window.__w12.trackOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w12.mseOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w12.ksOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w12.audioOk)").second).toEqual("true")

            // Disabled FEATURE_MEDIA: isTypeSupported = false & requestMediaKeySystemAccess rejects
            val offRt = createW12MediaRuntime(
                capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to false)
            )
            try {
                offRt.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://media-w12-off.test/")
                expect(offRt.evaluateJavaScript("String(MediaSource.isTypeSupported('video/mp4'))").second).toEqual("false")
                offRt.evaluateJavaScript(
                    "window.__emeRej = ''; navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{}]).catch(function(e){ window.__emeRej = e.name; });"
                )
                repeat(5) { offRt.stepPeriodicTick(5f) }
                expect(offRt.evaluateJavaScript("window.__emeRej").second).toEqual("NotSupportedError")
            } finally {
                offRt.dispose()
            }

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebMediaElementController object-fit/poster/tracks and NjsMediaSourceBridge refeed + seek paths", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW12MediaRuntime(jsErrors = jsErrors)
        val fakeDelegate = W12TrackingVideoPlayer()
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="slot"></div>
                  <video id="vfit" style="object-fit: fill;" poster="https://media-w12.test/missing.png">
                    <track src="subs_default.vtt">
                  </video>
                  <video id="vnone" style="object-fit: scale-down;"></video>
                </body></html>
                """.trimIndent(),
                "https://media-w12-el.test/index.html"
            )
            val doc = runtime.engine.document
            val slot = doc.getElementById("slot")!!
            val videoEl = doc.createElement("video").apply {
                setAttribute("id", "v")
                setAttribute("muted", "")
                setAttribute("loop", "")
            }
            slot.appendChild(videoEl)
            val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
            runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)
            WebMediaElementController.ensureVideoPlayerImpl(doc.getElementById("vfit")!!, runtime.engine)
            WebMediaElementController.ensureVideoPlayerImpl(doc.getElementById("vnone")!!, runtime.engine)
            WebMediaElementController.loadMediaElementSource(doc.getElementById("vfit")!!, runtime.engine)
            WebMediaElementController.pumpMediaSourceBridges(runtime.engine)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
