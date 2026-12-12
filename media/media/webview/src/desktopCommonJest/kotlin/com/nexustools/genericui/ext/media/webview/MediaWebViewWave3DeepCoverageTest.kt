package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave3WebViewRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList(),
    svgEnabled: Boolean = true
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    MediaWebViewExtension.register()
    MediaWebViewFeaturePlugin.registerAlienExtensions()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_MEDIA to true,
            WebViewCapabilities.FEATURE_SVG to svgEnabled
        ),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun buildWave3WavBytes(
    audioFormat: Int,
    channels: Int,
    sampleRate: Int,
    bitsPerSample: Int,
    dataPayload: ByteArray,
    includeExtraOddChunk: Boolean = false
): ByteArray {
    fun le16(v: Int): ByteArray = byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())
    fun le32(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 24) and 0xFF).toByte()
    )
    val byteRate = sampleRate * channels * (bitsPerSample / 8)
    val blockAlign = channels * (bitsPerSample / 8)
    val fmtChunk = "fmt ".encodeToByteArray() + le32(16) +
        le16(audioFormat) + le16(channels) + le32(sampleRate) +
        le32(byteRate) + le16(blockAlign) + le16(bitsPerSample)
    val extraChunk = if (includeExtraOddChunk) {
        "JUNK".encodeToByteArray() + le32(3) + byteArrayOf(1, 2, 3, 0)
    } else {
        ByteArray(0)
    }
    val dataChunk = "data".encodeToByteArray() + le32(dataPayload.size) + dataPayload
    val body = "WAVE".encodeToByteArray() + fmtChunk + extraChunk + dataChunk
    return "RIFF".encodeToByteArray() + le32(body.size) + body
}

private fun mp4BoxW3(type: String, payload: ByteArray): ByteArray {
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

private fun be32W3(dst: ByteArray, off: Int, v: Int) {
    dst[off] = ((v ushr 24) and 0xFF).toByte()
    dst[off + 1] = ((v ushr 16) and 0xFF).toByte()
    dst[off + 2] = ((v ushr 8) and 0xFF).toByte()
    dst[off + 3] = (v and 0xFF).toByte()
}

private fun buildW3Fmp4Init(trackId: Int, isAudio: Boolean, timescale: Int = 90000): ByteArray {
    val ftyp = mp4BoxW3("ftyp", ByteArray(8).apply {
        "isom".forEachIndexed { i, c -> this[i] = c.code.toByte() }
        be32W3(this, 4, 512)
    })
    val mvhd = mp4BoxW3("mvhd", ByteArray(100).apply { be32W3(this, 12, 1000) })
    val trex = mp4BoxW3("trex", ByteArray(24).apply {
        be32W3(this, 4, trackId)
        be32W3(this, 8, 1)
        be32W3(this, 12, 3000)
    })
    val mvex = mp4BoxW3("mvex", trex)
    val tkhd = ByteArray(84).apply {
        be32W3(this, 12, trackId)
        if (!isAudio) {
            be32W3(this, 76, 320 shl 16)
            be32W3(this, 80, 240 shl 16)
        }
    }
    val mdhd = ByteArray(24).apply {
        be32W3(this, 12, timescale)
        this[20] = 0x15
        this[21] = 0xC7.toByte()
    }
    val hdlr = ByteArray(25).apply {
        (if (isAudio) "soun" else "vide").forEachIndexed { i, c -> this[8 + i] = c.code.toByte() }
    }
    val mdia = mp4BoxW3("mdia", mp4BoxW3("mdhd", mdhd) + mp4BoxW3("hdlr", hdlr))
    val trak = mp4BoxW3("trak", mp4BoxW3("tkhd", tkhd) + mdia)
    return ftyp + mp4BoxW3("moov", mvhd + mvex + trak)
}

private fun buildW3Fmp4Seg(seq: Int, trackId: Int, bmdt: Int, count: Int, dur: Int): ByteArray {
    val mfhd = mp4BoxW3("mfhd", ByteArray(8).apply { be32W3(this, 4, seq) })
    val tfhd = mp4BoxW3("tfhd", ByteArray(12).apply {
        this[3] = 0x08
        be32W3(this, 4, trackId)
        be32W3(this, 8, dur)
    })
    val tfdt = mp4BoxW3("tfdt", ByteArray(8).apply { be32W3(this, 4, bmdt) })
    val trun = mp4BoxW3("trun", ByteArray(8).apply { be32W3(this, 4, count) })
    val moof = mp4BoxW3("moof", mfhd + mp4BoxW3("traf", tfhd + tfdt + trun))
    val mdat = mp4BoxW3("mdat", ByteArray(64) { it.toByte() })
    return moof + mdat
}

private fun buildW3SidxBox(version: Int, timescale: Int, ept: Long, subDur: Int): ByteArray {
    val full = if (version == 0) {
        ByteArray(36).apply {
            this[0] = 0
            be32W3(this, 4, 1)
            be32W3(this, 8, timescale)
            be32W3(this, 12, ept.toInt())
            this[23] = 1
            be32W3(this, 28, subDur)
        }
    } else {
        ByteArray(44).apply {
            this[0] = 1
            be32W3(this, 4, 1)
            be32W3(this, 8, timescale)
            be32W3(this, 16, ept.toInt())
            this[31] = 1
            be32W3(this, 36, subDur)
        }
    }
    return mp4BoxW3("sidx", full)
}

private fun toJsU8W3(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

@JestSuite
val mediaWebViewWave3DeepCoverageSuite: JestSuiteNode = jestSuite("MediaWebViewWave3DeepCoverageTest") {

    it("covers WebWavDecoder 8/16/24/32-bit PCM & IEEE float plus WebMediaCodecCapabilities MIME edge cases", timeoutMs = 15_000L) {
        // Guards
        expect(WebWavDecoder.decodeOrNull(ByteArray(10))).toBeNull()
        expect(WebWavDecoder.decodeOrNull(ByteArray(44))).toBeNull()

        // 8-bit PCM stereo + odd JUNK chunk
        val wav8 = buildWave3WavBytes(1, 2, 22050, 8, byteArrayOf(0, 128.toByte(), 255.toByte(), 64), includeExtraOddChunk = true)
        val dec8 = WebWavDecoder.decodeOrNull(wav8)!!
        expect(dec8.channels).toBe(2)
        expect(dec8.frameCount).toBe(2)
        expect(dec8.channelSamples(1).size).toBe(2)

        // 24-bit PCM mono
        val wav24 = buildWave3WavBytes(1, 1, 48000, 24, byteArrayOf(0, 0, 64, 0, 0, (-64).toByte()))
        val dec24 = WebWavDecoder.decodeOrNull(wav24)!!
        expect(dec24.frameCount).toBe(2)

        // 32-bit int PCM mono
        val wav32Int = buildWave3WavBytes(1, 1, 48000, 32, byteArrayOf(0, 0, 0, 64))
        val dec32Int = WebWavDecoder.decodeOrNull(wav32Int)!!
        expect(dec32Int.frameCount).toBe(1)

        // 32-bit IEEE float PCM mono
        val fltBits = 0.5f.toRawBits()
        val wav32Flt = buildWave3WavBytes(
            3, 1, 44100, 32,
            byteArrayOf(
                (fltBits and 0xFF).toByte(),
                ((fltBits ushr 8) and 0xFF).toByte(),
                ((fltBits ushr 16) and 0xFF).toByte(),
                ((fltBits ushr 24) and 0xFF).toByte()
            )
        )
        val dec32Flt = WebWavDecoder.decodeOrNull(wav32Flt)!!
        expect(dec32Flt.samplesInterleaved[0] > 0.4f).toBe(true)

        // WebMediaCodecCapabilities edge cases
        expect(WebMediaCodecCapabilities.canPlayType("")).toBe("")
        expect(WebMediaCodecCapabilities.canPlayType("invalid")).toBe("")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"")).toBe("")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"\"")).toBe("")
        expect(WebMediaCodecCapabilities.canPlayType("video/mp4; codecs=\"avc1.42E01E, \"")).toBe("")
        expect(WebMediaCodecCapabilities.canPlayType("audio/aac; codecs=\"aac\"")).toBe("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/mpeg; codecs=\"mp4a.6b\"")).toBe("probably")
        expect(WebMediaCodecCapabilities.canPlayType("audio/mpeg; codecs=\"mp4a.40.2\"")).toBe("")
        expect(WebMediaCodecCapabilities.isMseTypeSupported("audio/mpeg")).toBe(true)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("audio/flac")).toBe(false)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("audio/aac")).toBe(true)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("video/mp4")).toBe(false)
        expect(WebMediaCodecCapabilities.isMseTypeSupported("video/mp4; codecs=\"\"")).toBe(false)
    }

    it("covers NjsMediaSourceBridge sidx, dual SourceBuffers, SourceBuffer controls, EME keyids/cenc, and URL revoke/detach", timeoutMs = 25_000L) {
        val vInit = buildW3Fmp4Init(1, isAudio = false, timescale = 90000)
        val vSeg = buildW3Fmp4Seg(1, 1, 0, 60, 3000)
        val aInit = buildW3Fmp4Init(2, isAudio = true, timescale = 48000)
        val aSeg = buildW3Fmp4Seg(1, 2, 0, 48, 2000)
        val sidxV0 = buildW3SidxBox(0, 1000, 0L, 2000)
        val sidxV1 = buildW3SidxBox(1, 1000, 2000L, 3000)

        // Build v1 pssh box with 16-byte KID
        val kid = ByteArray(16) { (it + 0x10).toByte() }
        val psshPayload = ByteArray(4 + 16 + 4 + 16 + 4).apply {
            this[0] = 1
            // systemId = ClearKey 1077efec-c0b2-4d02-ace3-3c1e52e2fb4b
            this[23] = 1 // kidCount = 1
            kid.copyInto(this, 24)
        }
        val psshBox = mp4BoxW3("pssh", psshPayload)

        val jsErrors = ArrayList<String>()
        val runtime = createWave3WebViewRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <html><body>
                  <video id="v" width="320" height="240"></video>
                  <script>
                    const v = document.getElementById('v');
                    v.playbackRate = 0.1;
                    const ms = new MediaSource();
                    const objUrl = URL.createObjectURL(ms);
                    v.src = objUrl;
                    window.__results = {};
                    ms.addEventListener('sourceopen', () => {
                      ms.duration = 12.0;
                      ms.setLiveSeekableRange(0, 12);
                      ms.clearLiveSeekableRange();

                      let badDur = false;
                      try { ms.duration = -1; } catch (e) { badDur = true; }
                      let badLive = false;
                      try { ms.setLiveSeekableRange(5, 2); } catch (e) { badLive = true; }

                      const sbV = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                      const sbA = ms.addSourceBuffer('audio/mp4; codecs="mp4a.40.2"');
                      window.__results.sbCount = ms.sourceBuffers.length;
                      window.__results.sbIdxMatch = ms.sourceBuffers[0] === sbV;
                      window.__results.iterCount = [...ms.sourceBuffers].length;

                      sbV.mode = 'sequence';
                      sbV.mode = 'segments';
                      sbV.timestampOffset = 0.0;
                      sbV.appendWindowStart = 0.0;
                      sbV.appendWindowEnd = 30.0;
                      let badMode = false;
                      try { sbV.mode = 'invalid'; } catch (e) { badMode = true; }
                      let badArg = false;
                      try { sbV.appendBuffer('not-bytes'); } catch (e) { badArg = true; }

                      sbV.addEventListener('updateend', () => {
                        if (!window.__vDone) {
                          window.__vDone = true;
                          sbA.appendBuffer(${toJsU8W3(aInit + aSeg)});
                        } else if (!window.__removedDone) {
                          window.__removedDone = true;
                          sbV.remove(0, 0.5);
                        }
                      });
                      sbA.addEventListener('updateend', () => {
                        if (!window.__aDone) {
                          window.__aDone = true;
                          // Appending to sbV again then aborting
                          sbV.appendBuffer(${toJsU8W3(sidxV1)});
                          sbV.abort();
                          // Track list iterators
                          const aList = [...v.audioTracks];
                          const vList = [...v.videoTracks];
                          window.__results.trackIterOk = Array.isArray(aList) && Array.isArray(vList);
                          window.__results.badDur = badDur;
                          window.__results.badLive = badLive;
                          window.__results.badMode = badMode;
                          window.__results.badArg = badArg;
                          window.__results.bufStart = v.buffered.length > 0 ? v.buffered.start(0) : -1;
                        }
                      });
                      sbV.appendBuffer(${toJsU8W3(vInit + sidxV0 + vSeg)});

                      // EME ClearKey keyids & cenc pssh + bad JWK rejection
                      const ev1 = new MediaEncryptedEvent('encrypted', { initDataType: 'cenc', initData: ${toJsU8W3(psshBox)} });
                      const ev2 = new MediaKeyMessageEvent('message', { messageType: 'license-request' });
                      window.__results.emeEvOk = ev1.initDataType === 'cenc' && ev2.messageType === 'license-request';

                      navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{
                        initDataTypes: ['keyids', 'cenc'],
                        videoCapabilities: [{ contentType: 'video/mp4; codecs="avc1.42E01E"' }]
                      }]).then(acc => acc.createMediaKeys()).then(mk => {
                        const s1 = mk.createSession();
                        const keyIdsBytes = new TextEncoder().encode('{"kids":["AQIDBAUGBwgJCgsMDQ4PEA"]}');
                        s1.generateRequest('keyids', keyIdsBytes).then(() => {
                          const badJwk = new TextEncoder().encode('{"keys":[{"kty":"RSA","k":"AA","kid":"AA"}]}');
                          s1.update(badJwk).catch(() => {
                            window.__results.badJwkRejected = true;
                            s1.close().then(() => s1.remove()).then(() => {
                              window.__results.sessionClosed = true;
                            });
                          });
                        });
                        const s2 = mk.createSession();
                        s2.generateRequest('cenc', ${toJsU8W3(psshBox)});
                      });
                    });
                    window.__cleanup = () => {
                      const sbs = [...ms.sourceBuffers];
                      if (sbs.length > 1) ms.removeSourceBuffer(sbs[1]);
                      ms.endOfStream('network');
                      URL.revokeObjectURL(objUrl);
                      v.src = '';
                    };
                  </script>
                </body></html>
                """.trimIndent(),
                "https://wave3-mse.local/"
            )
            runtime.stepPeriodicTick(16f)
            runtime.evaluateJavaScript("window.__cleanup();")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__results.sbCount").second).toEqual("2")
            expect(runtime.evaluateJavaScript("window.__results.sbIdxMatch").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.iterCount").second).toEqual("2")
            expect(runtime.evaluateJavaScript("window.__results.trackIterOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.badDur").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.badLive").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.badMode").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.badArg").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.emeEvOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.badJwkRejected").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__results.sessionClosed").second).toEqual("true")
        } finally {
            runtime.dispose()
        }
    }

    it("covers video poster PNG/invalid/SVG-blocked, object-fit styles, and Web Audio suspend/resume/nodes", timeoutMs = 20_000L) {
        val posterImg = ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4) { 180.toByte() })
        val pngBytes = LibPngCodec.encode(posterImg)
        val pngUrl = DataUrlCodec.encodeBytes(pngBytes, "image/png")

        val jsErrors = ArrayList<String>()
        val runtime = createWave3WebViewRuntime(jsErrors = jsErrors, svgEnabled = false)
        try {
            runtime.loadHtml(
                """
                <html><body>
                  <video id="v1" width="64" height="64" poster="$pngUrl" style="object-fit: cover"></video>
                  <video id="v2" width="64" height="64" poster="data:image/png;base64,AAAA" object-fit="fill"></video>
                  <video id="v3" width="64" height="64" poster="data:image/svg+xml;utf8,<svg/>" object-fit="none"></video>
                  <script>
                    const ctx = new AudioContext({ sampleRate: 44100 });
                    const osc = ctx.createOscillator();
                    const gain = ctx.createGain();
                    const analyser = ctx.createAnalyser();
                    analyser.fftSize = 256;
                    gain.gain.setValueAtTime(0.5, ctx.currentTime);
                    gain.gain.linearRampToValueAtTime(0.8, ctx.currentTime + 0.1);
                    osc.connect(gain);
                    gain.connect(analyser);
                    analyser.connect(ctx.destination);
                    osc.start(0);
                    analyser.getByteTimeDomainData(new Uint8Array(analyser.frequencyBinCount));
                    analyser.getFloatTimeDomainData(new Float32Array(analyser.frequencyBinCount));
                    analyser.getByteFrequencyData(new Uint8Array(analyser.frequencyBinCount));
                    analyser.getFloatFrequencyData(new Float32Array(analyser.frequencyBinCount));
                    osc.stop(0.05);
                    gain.disconnect();
                    window.__audioOk = false;
                    ctx.suspend().then(() => ctx.resume()).then(() => ctx.close()).then(() => {
                      window.__audioOk = ctx.state === 'closed';
                    });
                    const offline = new OfflineAudioContext({ numberOfChannels: 2, length: 64, sampleRate: 44100 });
                    const oGain = offline.createGain();
                    oGain.connect(offline.destination);
                    window.__offlineOk = false;
                    offline.startRendering().then((buf) => {
                      window.__offlineOk = buf.numberOfChannels === 2 && buf.length === 64;
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://wave3-poster.local/"
            )
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__audioOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__offlineOk").second).toEqual("true")

            val v1 = runtime.engine.document.getElementById("v1")!!
            val cap = MediaWebViewFeaturePlugin.captureCanvasToImageBuffer(v1, runtime.engine)
            // Video has no decoded frame, so captureCanvasToImageBuffer returns null while posterImage is cached on impl
            val impl1 = WebMediaElementController.getAttachedVideoPlayerImpl(v1)
            expect(impl1?.posterImage).toBeNotNull()
            expect(cap).toBeNull()
        } finally {
            runtime.dispose()
        }
    }
}
