package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave2MediaRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true),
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
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun mp4Box(type: String, payload: ByteArray): ByteArray {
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

private fun writeBe32(dst: ByteArray, offset: Int, value: Int) {
    dst[offset] = ((value ushr 24) and 0xFF).toByte()
    dst[offset + 1] = ((value ushr 16) and 0xFF).toByte()
    dst[offset + 2] = ((value ushr 8) and 0xFF).toByte()
    dst[offset + 3] = (value and 0xFF).toByte()
}

private fun concatBytes(vararg chunks: ByteArray): ByteArray {
    val total = chunks.sumOf { it.size }
    val out = ByteArray(total)
    var off = 0
    for (c in chunks) {
        c.copyInto(out, off)
        off += c.size
    }
    return out
}

private fun buildFmp4TrackBox(
    trackId: Int,
    handlerType: String,
    timescale: Int,
    width: Int = 0,
    height: Int = 0
): ByteArray {
    val tkhd = ByteArray(84).apply {
        this[0] = 0
        writeBe32(this, 12, trackId)
        if (width > 0 && height > 0) {
            writeBe32(this, 76, width shl 16)
            writeBe32(this, 80, height shl 16)
        }
    }
    val mdhd = ByteArray(24).apply {
        this[0] = 0
        writeBe32(this, 12, timescale)
        writeBe32(this, 16, 0)
        this[20] = 0x15
        this[21] = 0xC7.toByte() // 'eng'
    }
    val hdlr = ByteArray(25).apply {
        for (i in 0 until 4) this[8 + i] = handlerType[i].code.toByte()
    }
    val mdia = mp4Box("mdia", concatBytes(mp4Box("mdhd", mdhd), mp4Box("hdlr", hdlr)))
    return mp4Box("trak", concatBytes(mp4Box("tkhd", tkhd), mdia))
}

private fun buildFmp4InitSegment(includeSecondVideoTrack: Boolean = false): ByteArray {
    val ftyp = mp4Box("ftyp", ByteArray(8).apply {
        "isom".forEachIndexed { idx, c -> this[idx] = c.code.toByte() }
        writeBe32(this, 4, 512)
    })
    val mvhd = mp4Box("mvhd", ByteArray(100).apply {
        this[0] = 0
        writeBe32(this, 12, 1000)
        writeBe32(this, 16, 0)
    })
    val trex1 = mp4Box("trex", ByteArray(24).apply {
        writeBe32(this, 4, 1)
        writeBe32(this, 8, 1)
        writeBe32(this, 12, 3000)
    })
    val mvex = mp4Box("mvex", trex1)
    val videoTrak1 = buildFmp4TrackBox(trackId = 1, handlerType = "vide", timescale = 90000, width = 320, height = 240)
    val audioTrak = buildFmp4TrackBox(trackId = 2, handlerType = "soun", timescale = 48000)
    val moovChildren = if (includeSecondVideoTrack) {
        val videoTrak2 = buildFmp4TrackBox(trackId = 3, handlerType = "vide", timescale = 90000, width = 640, height = 480)
        concatBytes(mvhd, mvex, videoTrak1, audioTrak, videoTrak2)
    } else {
        concatBytes(mvhd, mvex, videoTrak1, audioTrak)
    }
    return concatBytes(ftyp, mp4Box("moov", moovChildren))
}

private fun buildFmp4MediaSegment(
    seqNumber: Int,
    trackId: Int,
    baseMediaDecodeTimeTicks: Int,
    sampleCount: Int,
    sampleDurationTicks: Int
): ByteArray {
    val mfhd = mp4Box("mfhd", ByteArray(8).apply {
        writeBe32(this, 4, seqNumber)
    })
    val tfhd = mp4Box("tfhd", ByteArray(12).apply {
        this[3] = 0x08 // default-sample-duration-present
        writeBe32(this, 4, trackId)
        writeBe32(this, 8, sampleDurationTicks)
    })
    val tfdt = mp4Box("tfdt", ByteArray(8).apply {
        this[0] = 0
        writeBe32(this, 4, baseMediaDecodeTimeTicks)
    })
    val trun = mp4Box("trun", ByteArray(8).apply {
        writeBe32(this, 4, sampleCount)
    })
    val traf = mp4Box("traf", concatBytes(tfhd, tfdt, trun))
    val moof = mp4Box("moof", concatBytes(mfhd, traf))
    val mdat = mp4Box("mdat", ByteArray(32) { it.toByte() })
    return concatBytes(moof, mdat)
}

private fun toJsUint8ArrayLiteral(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

@JestSuite
val wave2MediaCodecsTracksMseSuite: JestSuiteNode = jestSuite("Wave2MediaCodecsTracksMseTest") {

    it("canPlayTypeMatrixAndMseIsTypeSupportedValidateRfc6381Codecs", timeoutMs = 20_000L) {
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4")).toEqual("maybe")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"avc1.42E01E, mp4a.40.2\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"avc3.42E01E\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"hev1.1.6.L93.B0\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"hvc1.1.6.L93.B0\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"mp4v.20.9\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"av01.0.04M.08\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"vp09.00.10.08\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/webm")).toEqual("maybe")
        expect(WebMediaCodecCapabilities.canPlayType("video/webm; codecs=\"vp8, vorbis\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/webm; codecs=\"vp9, opus\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/webm; codecs=\"vp09.00.10.08, opus\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/ogg")).toEqual("maybe")
        expect(WebMediaCodecCapabilities.canPlayType("video/ogg; codecs=\"theora, vorbis\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/x-matroska; codecs=\"avc1.42E01E, ac-3\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("video/x-matroska; codecs=\"hev1.1.6.L93.B0, ec-3\"")).toEqual("probably")

        expect(WebMediaCodecCapabilities.canPlayType("audio/mp4")).toEqual("maybe")
        expect(WebMediaCodecCapabilities.canPlayType("audio/mp4; codecs=\"mp4a.40.2\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/mpeg")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/mpeg; codecs=\"mp3\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/webm; codecs=\"opus\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/ogg; codecs=\"speex\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/wav")).toEqual("maybe")
        expect(WebMediaCodecCapabilities.canPlayType("audio/wave; codecs=\"1\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/x-wav; codecs=\"pcm\"")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/flac")).toEqual("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/aac")).toEqual("probably")

        // Reject bogus codecs, unknown containers, and video codecs on audio containers
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"bogus\"")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"avc1.xyz\"")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"\"")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("video/unknown")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("text/html")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("audio/mp4; codecs=\"avc1.42E01E\"")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("audio/mp4; codecs=\"avc1.42E01E, mp4a.40.2\"")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("audio/webm; codecs=\"vp9\"")).toEqual("")
        expect(WebMediaCodecCapabilities.canPlayType("audio/ogg; codecs=\"theora\"")).toEqual("")

        // MSE strict checks
        expect(WebMediaCodecCapabilities.isMseTypeSupported("video/mp4")).toBe(false)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("audio/mp4")).toBe(false)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("video/webm")).toBe(false)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("video/mp4; codecs=\"avc1.42E01E, mp4a.40.2\"")).toBe(true)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("video/webm; codecs=\"vp9, opus\"")).toBe(true)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("audio/mp4; codecs=\"avc1.42E01E\"")).toBe(false)

        val jsErrors = ArrayList<String>()
        val prevFactory = GenericUI.activeFactory
        val runtime = createWave2MediaRuntime(jsErrors = jsErrors)
        try {
            MediaExtension.resetProvidersForTest()
            MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
            runtime.loadHtml("<html><body><video id='v'></video><audio id='a'></audio></body></html>", "https://codecs.local/")
            val out = runtime.evaluateJavaScript(
                """
                (function () {
                  var v = document.getElementById('v');
                  var a = document.getElementById('a');
                  return [
                    v.canPlayType('video/mp4') === 'maybe',
                    v.canPlayType('video/mp4; codecs="avc1.42E01E, mp4a.40.2"') === 'probably',
                    a.canPlayType('audio/mp4; codecs="avc1.42E01E"') === '',
                    v.canPlayType('video/webm; codecs="bogus"') === '',
                    MediaSource.isTypeSupported('video/mp4') === false,
                    MediaSource.isTypeSupported('video/mp4; codecs="avc1.42E01E, mp4a.40.2"') === true,
                    MediaSource.isTypeSupported('audio/webm; codecs="opus"') === true
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(out).toEqual("true|true|true|true|true|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
            MediaExtension.resetProvidersForTest()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("audioTrackListAndVideoTrackListSupportMutuallyExclusiveSelectionAndEvents", timeoutMs = 25_000L) {
        val initBytes = buildFmp4InitSegment(includeSecondVideoTrack = true)
        val segBytes = buildFmp4MediaSegment(
            seqNumber = 1,
            trackId = 1,
            baseMediaDecodeTimeTicks = 0,
            sampleCount = 30,
            sampleDurationTicks = 3000
        )
        val jsErrors = ArrayList<String>()
        val prevFactory = GenericUI.activeFactory
        val runtime = createWave2MediaRuntime(jsErrors = jsErrors)
        try {
            MediaExtension.resetProvidersForTest()
            MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
            runtime.loadHtml(
                """
                <html><body>
                  <video id="v"></video>
                  <script>
                    window.__trackLog = [];
                    const v = document.getElementById('v');
                    v.audioTracks.addEventListener('addtrack', (e) => window.__trackLog.push('a_add:' + e.track.id));
                    v.videoTracks.addEventListener('addtrack', (e) => window.__trackLog.push('v_add:' + e.track.id));
                    v.audioTracks.addEventListener('change', () => window.__trackLog.push('a_change'));
                    v.videoTracks.addEventListener('change', () => window.__trackLog.push('v_change:' + v.videoTracks.selectedIndex));

                    const ms = new MediaSource();
                    const url = URL.createObjectURL(ms);
                    v.src = url;
                    ms.addEventListener('sourceopen', () => {
                      const sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E, mp4a.40.2"');
                      sb.addEventListener('updateend', () => {
                        if (!window.__segDone) {
                          window.__segDone = true;
                          sb.appendBuffer(${toJsUint8ArrayLiteral(segBytes)});
                          return;
                        }
                        if (ms.readyState === 'open') {
                          ms.endOfStream();
                        }
                        const vt0 = v.videoTracks[0];
                        const vt1 = v.videoTracks[1];
                        const at0 = v.audioTracks[0];
                        const initialSelIdx = v.videoTracks.selectedIndex;
                        const initT0Sel = vt0.selected;
                        const initT1Sel = vt1.selected;

                        vt1.selected = true;
                        const afterSelect1Idx = v.videoTracks.selectedIndex;
                        const afterT0Sel = vt0.selected;
                        const afterT1Sel = vt1.selected;

                        vt1.selected = false;
                        const afterClearIdx = v.videoTracks.selectedIndex;

                        at0.enabled = false;
                        const atDisabled = (at0.enabled === false);

                        window.__tracksCheck = {
                          protos: (v.audioTracks instanceof AudioTrackList) &&
                            (v.audioTracks instanceof EventTarget) &&
                            (v.videoTracks instanceof VideoTrackList) &&
                            (v.videoTracks instanceof EventTarget) &&
                            (at0 instanceof AudioTrack) &&
                            (vt0 instanceof VideoTrack),
                          counts: v.audioTracks.length === 1 && v.videoTracks.length === 2,
                          byId: v.audioTracks.getTrackById(at0.id) === at0 &&
                            v.videoTracks.getTrackById(vt1.id) === vt1 &&
                            v.videoTracks.getTrackById('missing') === null,
                          sourceBufRef: vt0.sourceBuffer === sb && at0.sourceBuffer === sb,
                          mutuallyExclusive: initialSelIdx === 0 && initT0Sel === true && initT1Sel === false &&
                            afterSelect1Idx === 1 && afterT0Sel === false && afterT1Sel === true &&
                            afterClearIdx === -1 && atDisabled
                        };
                      });
                      sb.appendBuffer(${toJsUint8ArrayLiteral(initBytes)});
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://tracks.local/"
            )
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__tracksCheck.protos").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__tracksCheck.counts").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__tracksCheck.byId").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__tracksCheck.sourceBufRef").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__tracksCheck.mutuallyExclusive").second).toEqual("true")
            val log = runtime.evaluateJavaScript("window.__trackLog.join(',')").second.orEmpty()
            expect(log.contains("a_add:")).toBe(true)
            expect(log.contains("v_add:")).toBe(true)
            expect(log.contains("v_change:1")).toBe(true)
            expect(log.contains("v_change:-1")).toBe(true)
            expect(log.contains("a_change")).toBe(true)
        } finally {
            runtime.dispose()
            MediaExtension.resetProvidersForTest()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("mediaSourceFmp4AppendBufferBufferedTimeRangesRemoveAndEndOfStreamWorkEndToEnd", timeoutMs = 25_000L) {
        val initBytes = buildFmp4InitSegment(includeSecondVideoTrack = false)
        // 60 samples * 3000 ticks @ 90000Hz = 2.0s ([0.0, 2.0])
        val seg1 = buildFmp4MediaSegment(
            seqNumber = 1,
            trackId = 1,
            baseMediaDecodeTimeTicks = 0,
            sampleCount = 60,
            sampleDurationTicks = 3000
        )
        // 75 samples * 3000 ticks @ 90000Hz = 2.5s ([2.0, 4.5])
        val seg2 = buildFmp4MediaSegment(
            seqNumber = 2,
            trackId = 1,
            baseMediaDecodeTimeTicks = 180000,
            sampleCount = 75,
            sampleDurationTicks = 3000
        )

        val jsErrors = ArrayList<String>()
        val prevFactory = GenericUI.activeFactory
        val runtime = createWave2MediaRuntime(jsErrors = jsErrors)
        try {
            MediaExtension.resetProvidersForTest()
            MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
            runtime.loadHtml(
                """
                <html><body>
                  <video id="v" width="320" height="240"></video>
                  <script>
                    window.__mseEvents = [];
                    const blobUrl = URL.createObjectURL(new Blob(['hello-blob'], { type: 'text/plain' }));
                    const v = document.getElementById('v');
                    const ms = new MediaSource();
                    const msUrl = URL.createObjectURL(ms);
                    v.src = msUrl;

                    ms.addEventListener('sourceopen', () => window.__mseEvents.push('sourceopen:' + ms.readyState));
                    ms.addEventListener('sourceended', () => window.__mseEvents.push('sourceended:' + ms.readyState));

                    ms.addEventListener('sourceopen', () => {
                      let missingCodecsRejected = false;
                      try { ms.addSourceBuffer('video/mp4'); } catch (e) { missingCodecsRejected = (e.name === 'NotSupportedError'); }

                      const sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E, mp4a.40.2"');
                      sb.addEventListener('updatestart', () => window.__mseEvents.push('updatestart'));
                      sb.addEventListener('update', () => window.__mseEvents.push('update'));

                      let step = 0;
                      sb.addEventListener('updateend', () => {
                        window.__mseEvents.push('updateend:' + step);
                        if (step === 0) {
                          step = 1;
                          sb.appendBuffer(${toJsUint8ArrayLiteral(seg1)});
                        } else if (step === 1) {
                          step = 2;
                          sb.appendBuffer(${toJsUint8ArrayLiteral(seg2)});
                        } else if (step === 2) {
                          step = 3;
                          window.__mergedRange = [sb.buffered.length, sb.buffered.start(0), sb.buffered.end(0), v.buffered.end(0)];
                          sb.remove(1.0, 2.0);
                        } else if (step === 3) {
                          step = 4;
                          window.__splitRanges = [
                            sb.buffered.length,
                            sb.buffered.start(0), sb.buffered.end(0),
                            sb.buffered.start(1), sb.buffered.end(1)
                          ];
                          ms.endOfStream();
                          URL.revokeObjectURL(msUrl);
                          window.__mseDone = {
                            blobOk: blobUrl.indexOf('blob:') === 0 && msUrl.indexOf('blob:mediasource/') === 0,
                            missingCodecsRejected: missingCodecsRejected,
                            msEndState: ms.readyState,
                            vidReady: v.readyState,
                            vidDuration: v.duration,
                            msBufferedLen: v.buffered.length
                          };
                        }
                      });
                      sb.appendBuffer(${toJsUint8ArrayLiteral(initBytes)});
                      window.__updatingDuringAppend = sb.updating;
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://mse.local/"
            )
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__updatingDuringAppend").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mergedRange.join('|')").second).toEqual("1|0|4.5|4.5")
            expect(runtime.evaluateJavaScript("window.__splitRanges.join('|')").second).toEqual("2|0|1|2|4.5")
            expect(runtime.evaluateJavaScript("window.__mseDone.blobOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mseDone.missingCodecsRejected").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mseDone.msEndState").second).toEqual("ended")
            expect(runtime.evaluateJavaScript("window.__mseDone.vidReady").second).toEqual("4")
            expect(runtime.evaluateJavaScript("window.__mseDone.vidDuration").second).toEqual("4.5")
            expect(runtime.evaluateJavaScript("window.__mseDone.msBufferedLen").second).toEqual("2")

            val evts = runtime.evaluateJavaScript("window.__mseEvents.join(',')").second.orEmpty()
            expect(evts.contains("sourceopen:open")).toBe(true)
            expect(evts.contains("updatestart")).toBe(true)
            expect(evts.contains("update")).toBe(true)
            expect(evts.contains("updateend:3")).toBe(true)
            expect(evts.contains("sourceended:ended")).toBe(true)

            // Verify cleanup on document navigation
            val prevUrl = runtime.evaluateJavaScript("window.__msRefUrl || ''").second
            @Suppress("UNUSED_VARIABLE")
            val unused = prevUrl
            runtime.loadHtml("<html><body><p>navigated</p></body></html>", "https://mse.local/next.html")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
            MediaExtension.resetProvidersForTest()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("emeClearKeySupportsRequestAccessSessionGenerateRequestJwkUpdateAndSetMediaKeys", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val prevFactory = GenericUI.activeFactory
        val runtime = createWave2MediaRuntime(jsErrors = jsErrors)
        try {
            MediaExtension.resetProvidersForTest()
            MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
            runtime.loadHtml(
                """
                <html><body>
                  <video id="v"></video>
                  <script>
                    window.__emeResult = null;
                    window.__emeError = '';

                    navigator.requestMediaKeySystemAccess('com.bogus.drm', [{
                      initDataTypes: ['cenc'],
                      videoCapabilities: [{ contentType: 'video/mp4; codecs="avc1.42E01E"' }]
                    }]).then(
                      () => { window.__unknownRejected = false; },
                      (err) => { window.__unknownRejected = (err.name === 'NotSupportedError'); }
                    );

                    const enc = new TextEncoder();
                    const dec = new TextDecoder();
                    const kidBytes = new Uint8Array([0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15]);
                    const kidB64 = 'AAECAwQFBgcICQoLDA0ODw';
                    const keyB64 = 'AAECAwQFBgcICQoLDA0ODw';
                    const initData = enc.encode(JSON.stringify({ kids: [kidB64] }));
                    const jwkSet = enc.encode(JSON.stringify({
                      keys: [{ kty: 'oct', k: keyB64, kid: kidB64 }],
                      type: 'temporary'
                    }));
                    const badJwkSet = enc.encode(JSON.stringify({
                      keys: [{ kty: 'RSA', k: keyB64, kid: kidB64 }]
                    }));

                    const v = document.getElementById('v');
                    let messageEvtType = '';
                    let messagePayload = '';
                    let statusChanges = 0;
                    window.__badJwkRejected = false;

                    navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{
                      initDataTypes: ['keyids', 'cenc'],
                      videoCapabilities: [{ contentType: 'video/mp4; codecs="avc1.42E01E"' }],
                      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }]
                    }]).then((access) => {
                      const accessOk = (access instanceof MediaKeySystemAccess) &&
                        access.keySystem === 'org.w3.clearkey' &&
                        access.getConfiguration().initDataTypes.indexOf('keyids') >= 0;
                      return access.createMediaKeys().then((mk) => {
                        const mkOk = (mk instanceof MediaKeys);
                        return v.setMediaKeys(mk).then(() => {
                          const attachedOk = (v.mediaKeys === mk);
                          const session = mk.createSession('temporary');
                          session.addEventListener('message', (e) => {
                            messageEvtType = e.messageType;
                            messagePayload = dec.decode(new Uint8Array(e.message));
                          });
                          session.addEventListener('keystatuseschange', () => {
                            statusChanges++;
                          });
                          return session.generateRequest('keyids', initData).then(() => {
                            return session.update(badJwkSet).catch(() => {
                              window.__badJwkRejected = true;
                            }).then(() => session.update(jwkSet)).then(() => {
                              let iterCount = 0;
                              session.keyStatuses.forEach((st) => { if (st === 'usable') iterCount++; });
                              window.__emeResult = {
                                accessOk: accessOk,
                                mkOk: mkOk,
                                attachedOk: attachedOk,
                                sessionOk: (session instanceof MediaKeySession) && session.sessionId.length > 0,
                                msgOk: messageEvtType === 'license-request' && messagePayload.indexOf(kidB64) >= 0,
                                statusChangesOk: statusChanges >= 1,
                                statusMapOk: (session.keyStatuses instanceof MediaKeyStatusMap) &&
                                  session.keyStatuses.size === 1 &&
                                  session.keyStatuses.has(kidBytes) === true &&
                                  session.keyStatuses.get(kidBytes) === 'usable' &&
                                  iterCount === 1
                              };
                            });
                          });
                        });
                      });
                    }).catch((err) => {
                      window.__emeError = String(err);
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://eme.local/"
            )
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__emeError").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__unknownRejected").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__badJwkRejected").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__emeResult.accessOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__emeResult.mkOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__emeResult.attachedOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__emeResult.sessionOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__emeResult.msgOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__emeResult.statusChangesOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__emeResult.statusMapOk").second).toEqual("true")
        } finally {
            runtime.dispose()
            MediaExtension.resetProvidersForTest()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("incrementalMseAppendBufferFeedsPlayerAndProducesFramesBeforeEndOfStream", timeoutMs = 25_000L) {
        val initBytes = buildFmp4InitSegment(includeSecondVideoTrack = false)
        val seg1 = buildFmp4MediaSegment(
            seqNumber = 1,
            trackId = 1,
            baseMediaDecodeTimeTicks = 0,
            sampleCount = 60,
            sampleDurationTicks = 3000
        )
        val seg2 = buildFmp4MediaSegment(
            seqNumber = 2,
            trackId = 1,
            baseMediaDecodeTimeTicks = 180000,
            sampleCount = 60,
            sampleDurationTicks = 3000
        )
        val seg3 = buildFmp4MediaSegment(
            seqNumber = 3,
            trackId = 1,
            baseMediaDecodeTimeTicks = 360000,
            sampleCount = 60,
            sampleDurationTicks = 3000
        )
        val seg4 = buildFmp4MediaSegment(
            seqNumber = 4,
            trackId = 1,
            baseMediaDecodeTimeTicks = 540000,
            sampleCount = 60,
            sampleDurationTicks = 3000
        )
        val seg5 = buildFmp4MediaSegment(
            seqNumber = 5,
            trackId = 1,
            baseMediaDecodeTimeTicks = 720000,
            sampleCount = 60,
            sampleDurationTicks = 3000
        )

        val jsErrors = ArrayList<String>()
        val prevFactory = GenericUI.activeFactory
        val runtime = createWave2MediaRuntime(jsErrors = jsErrors)
        try {
            MediaExtension.resetProvidersForTest()
            MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
            runtime.loadHtml(
                """
                <html><body>
                  <video id="v" width="320" height="240"></video>
                  <script>
                    window.__liveEvents = [];
                    const v = document.getElementById('v');
                    ['loadedmetadata', 'loadeddata', 'canplay', 'canplaythrough'].forEach((evtName) => {
                      v.addEventListener(evtName, () => window.__liveEvents.push(evtName));
                    });

                    const ms = new MediaSource();
                    v.src = URL.createObjectURL(ms);
                    window.__ms = ms;

                    ms.addEventListener('sourceopen', () => {
                      const sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E, mp4a.40.2"');
                      window.__sb = sb;
                      sb.addEventListener('updateend', () => {
                        if (!window.__initAppended) {
                          window.__initAppended = true;
                          window.__readyAfterInitOnly = v.readyState;
                          v.play();
                          sb.appendBuffer(${toJsUint8ArrayLiteral(seg1)});
                          return;
                        }
                        if (!window.__firstSegDone) {
                          window.__firstSegDone = true;
                          window.__afterSeg1 = {
                            msState: ms.readyState,
                            readyState: v.readyState,
                            paused: v.paused,
                            videoWidth: v.videoWidth,
                            videoHeight: v.videoHeight,
                            bufferedEnd: v.buffered.length > 0 ? v.buffered.end(0) : -1
                          };
                        }
                      });
                      sb.appendBuffer(${toJsUint8ArrayLiteral(initBytes)});
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://live-mse.local/"
            )
            runtime.stepPeriodicTick(16f)

            val vidEl = runtime.engine.document.getElementById("v")!!
            val playerImpl = WebMediaElementController.getAttachedVideoPlayerImpl(vidEl)!!

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__readyAfterInitOnly").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__afterSeg1.msState").second).toEqual("open")
            expect(runtime.evaluateJavaScript("window.__afterSeg1.readyState").second).toEqual("4")
            expect(runtime.evaluateJavaScript("window.__afterSeg1.paused").second).toEqual("false")
            expect(runtime.evaluateJavaScript("window.__afterSeg1.videoWidth").second).toEqual("320")
            expect(runtime.evaluateJavaScript("window.__afterSeg1.videoHeight").second).toEqual("240")
            expect(runtime.evaluateJavaScript("window.__afterSeg1.bufferedEnd").second).toEqual("2")

            val liveEvtsAfterSeg1 = runtime.evaluateJavaScript("window.__liveEvents.join(',')").second.orEmpty()
            expect(liveEvtsAfterSeg1.contains("loadedmetadata")).toBe(true)
            expect(liveEvtsAfterSeg1.contains("canplay")).toBe(true)

            // Verify playerImpl already has real decoded frames and is actively playing WITHOUT endOfStream()
            expect(playerImpl.isMediaReady()).toBe(true)
            expect(playerImpl.isPlaying()).toBe(true)
            val firstFrame = MediaWebViewFeaturePlugin.captureCanvasToImageBuffer(vidEl, runtime.engine)
            expect(firstFrame).toBeNotNull()
            expect(firstFrame!!.width).toEqual(320)
            expect(firstFrame.height).toEqual(240)
            val firstFrameHash = firstFrame.bytes.contentHashCode()

            // Advance playback & append 4 more segments incrementally while still open
            runtime.stepPeriodicTick(50f)
            runtime.evaluateJavaScript("window.__sb.appendBuffer(${toJsUint8ArrayLiteral(seg2)});")
            runtime.stepPeriodicTick(50f)
            runtime.evaluateJavaScript("window.__sb.appendBuffer(${toJsUint8ArrayLiteral(seg3)});")
            runtime.stepPeriodicTick(50f)
            runtime.evaluateJavaScript("window.__sb.appendBuffer(${toJsUint8ArrayLiteral(seg4)});")
            runtime.stepPeriodicTick(50f)
            runtime.evaluateJavaScript("window.__sb.appendBuffer(${toJsUint8ArrayLiteral(seg5)});")
            runtime.stepPeriodicTick(50f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__ms.readyState").second).toEqual("open")
            expect(runtime.evaluateJavaScript("document.getElementById('v').paused").second).toEqual("false")
            expect(runtime.evaluateJavaScript("document.getElementById('v').duration").second).toEqual("10")
            expect(playerImpl.isPlaying()).toBe(true)
            expect(playerImpl.getDurationSeconds()).toEqual(10.0)
            // Initial metadata events should not have fired multiple times across periodic buffer growth
            val liveEvtsAfterGrowth = runtime.evaluateJavaScript("window.__liveEvents.filter(e => e === 'loadedmetadata').length").second
            expect(liveEvtsAfterGrowth).toEqual("1")

            val laterFrame = MediaWebViewFeaturePlugin.captureCanvasToImageBuffer(vidEl, runtime.engine)
            expect(laterFrame).toBeNotNull()
            expect(laterFrame!!.bytes.contentHashCode() != firstFrameHash || playerImpl.getCurrentTimeSeconds() > 0.0).toBe(true)
        } finally {
            runtime.dispose()
            MediaExtension.resetProvidersForTest()
            GenericUI.activeFactory = prevFactory
        }
    }
}
