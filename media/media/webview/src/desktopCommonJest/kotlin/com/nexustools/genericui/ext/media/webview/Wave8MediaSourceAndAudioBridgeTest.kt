package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave8MediaRuntime(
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

private fun w8Mp4Box(type: String, payload: ByteArray): ByteArray {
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

private fun w8Mp4Box64(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(16 + payload.size)
    val len = out.size.toLong()
    // size32 = 1 -> 64-bit extended size
    out[3] = 1
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    for (i in 0 until 8) {
        out[8 + i] = ((len ushr ((7 - i) * 8)) and 0xFFL).toByte()
    }
    payload.copyInto(out, 16)
    return out
}

private fun w8WriteBe32(dst: ByteArray, off: Int, v: Int) {
    dst[off] = ((v ushr 24) and 0xFF).toByte()
    dst[off + 1] = ((v ushr 16) and 0xFF).toByte()
    dst[off + 2] = ((v ushr 8) and 0xFF).toByte()
    dst[off + 3] = (v and 0xFF).toByte()
}

private fun w8WriteBe64(dst: ByteArray, off: Int, v: Long) {
    for (i in 0 until 8) {
        dst[off + i] = ((v ushr ((7 - i) * 8)) and 0xFFL).toByte()
    }
}

private fun w8Concat(vararg parts: ByteArray): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var pos = 0
    for (p in parts) {
        p.copyInto(out, pos)
        pos += p.size
    }
    return out
}

private fun w8EbmlElement(idBytes: ByteArray, payload: ByteArray, unknownSize: Boolean = false): ByteArray {
    val sizeBytes = if (unknownSize) {
        byteArrayOf(0xFF.toByte())
    } else {
        val sz = payload.size
        when {
            sz < 126 -> byteArrayOf((0x80 or sz).toByte())
            sz < 16382 -> byteArrayOf((0x40 or (sz ushr 8)).toByte(), (sz and 0xFF).toByte())
            else -> byteArrayOf(
                0x1F.toByte(),
                ((sz ushr 16) and 0xFF).toByte(),
                ((sz ushr 8) and 0xFF).toByte(),
                (sz and 0xFF).toByte()
            )
        }
    }
    return w8Concat(idBytes, sizeBytes, payload)
}

private fun w8BuildWebmWithInfoAndClusters(use8ByteDuration: Boolean): ByteArray {
    val ebmlHeader = w8EbmlElement(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), byteArrayOf(0x42, 0x86.toByte(), 0x81.toByte(), 0x01))
    val timecodeScale = w8EbmlElement(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), byteArrayOf(0x0F, 0x42, 0x40)) // 1_000_000 ns = 1ms
    val durPayload = if (use8ByteDuration) {
        ByteArray(8).also { w8WriteBe64(it, 0, java.lang.Double.doubleToRawLongBits(4000.0)) }
    } else {
        ByteArray(4).also { w8WriteBe32(it, 0, java.lang.Float.floatToRawIntBits(2500f)) }
    }
    val durElem = w8EbmlElement(byteArrayOf(0x44, 0x89.toByte()), durPayload)
    val infoElem = w8EbmlElement(byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66), w8Concat(timecodeScale, durElem))

    val trackNum = w8EbmlElement(byteArrayOf(0xD7.toByte()), byteArrayOf(1))
    val trackType = w8EbmlElement(byteArrayOf(0x83.toByte()), byteArrayOf(1))
    val trackEntry = w8EbmlElement(byteArrayOf(0xAE.toByte()), w8Concat(trackNum, trackType))
    val tracksElem = w8EbmlElement(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), trackEntry)

    fun makeCluster(tsMs: Int, useBlockGroup: Boolean): ByteArray {
        val tsPayload = byteArrayOf(((tsMs ushr 8) and 0xFF).toByte(), (tsMs and 0xFF).toByte())
        val tsElem = w8EbmlElement(byteArrayOf(0xE7.toByte()), tsPayload)
        val b1 = byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte(), 0xAA.toByte())
        val b2 = byteArrayOf(0x81.toByte(), 0x00, 0x28, 0x00, 0xBB.toByte())
        val blocks = if (useBlockGroup) {
            val blockElem1 = w8EbmlElement(byteArrayOf(0xA1.toByte()), b1)
            val bg = w8EbmlElement(byteArrayOf(0xA0.toByte()), blockElem1)
            val sb2 = w8EbmlElement(byteArrayOf(0xA3.toByte()), b2)
            w8Concat(bg, sb2)
        } else {
            val sb1 = w8EbmlElement(byteArrayOf(0xA3.toByte()), b1)
            val sb2 = w8EbmlElement(byteArrayOf(0xA3.toByte()), b2)
            w8Concat(sb1, sb2)
        }
        return w8EbmlElement(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), w8Concat(tsElem, blocks))
    }

    val c0 = makeCluster(0, useBlockGroup = true)
    val c1 = makeCluster(1500, useBlockGroup = false)
    val c2 = makeCluster(3000, useBlockGroup = false)
    val segElem = w8EbmlElement(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), w8Concat(infoElem, tracksElem, c0, c1, c2), unknownSize = true)
    return w8Concat(ebmlHeader, segElem)
}

private fun w8BuildWavBytes(bitsPerSample: Int, channels: Int, frames: Int): ByteArray {
    val bytesPerSample = bitsPerSample / 8
    val dataSize = frames * channels * bytesPerSample
    val out = ByteArray(44 + dataSize)
    "RIFF".forEachIndexed { i, c -> out[i] = c.code.toByte() }
    val riffSize = 36 + dataSize
    out[4] = (riffSize and 0xFF).toByte()
    out[5] = ((riffSize ushr 8) and 0xFF).toByte()
    out[6] = ((riffSize ushr 16) and 0xFF).toByte()
    out[7] = ((riffSize ushr 24) and 0xFF).toByte()
    "WAVEfmt ".forEachIndexed { i, c -> out[8 + i] = c.code.toByte() }
    out[16] = 16 // fmt chunk size
    out[20] = 1 // PCM
    out[22] = channels.toByte()
    val sr = 44100
    out[24] = (sr and 0xFF).toByte()
    out[25] = ((sr ushr 8) and 0xFF).toByte()
    out[26] = ((sr ushr 16) and 0xFF).toByte()
    out[27] = ((sr ushr 24) and 0xFF).toByte()
    val byteRate = sr * channels * bytesPerSample
    out[28] = (byteRate and 0xFF).toByte()
    out[29] = ((byteRate ushr 8) and 0xFF).toByte()
    out[30] = ((byteRate ushr 16) and 0xFF).toByte()
    out[31] = ((byteRate ushr 24) and 0xFF).toByte()
    out[32] = (channels * bytesPerSample).toByte()
    out[34] = bitsPerSample.toByte()
    "data".forEachIndexed { i, c -> out[36 + i] = c.code.toByte() }
    out[40] = (dataSize and 0xFF).toByte()
    out[41] = ((dataSize ushr 8) and 0xFF).toByte()
    out[42] = ((dataSize ushr 16) and 0xFF).toByte()
    out[43] = ((dataSize ushr 24) and 0xFF).toByte()
    if (bitsPerSample == 32) {
        for (i in 0 until frames * channels) {
            val off = 44 + i * 4
            val sample = if (i % 2 == 0) 0x40000000 else -0x40000000
            out[off] = (sample and 0xFF).toByte()
            out[off + 1] = ((sample ushr 8) and 0xFF).toByte()
            out[off + 2] = ((sample ushr 16) and 0xFF).toByte()
            out[off + 3] = ((sample ushr 24) and 0xFF).toByte()
        }
    }
    return out
}

@JestSuite
val wave8MediaSourceAndAudioBridgeSuite: JestSuiteNode = jestSuite("Wave8MediaSourceAndAudioBridgeTest") {

    it("covers ISO-BMFF v1 boxes, trun flags, partial split chunks, subarray append, and reopen-on-appendBuffer", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8MediaRuntime(jsErrors = jsErrors)
        try {
            // mvhd v1 (32 bytes), mvex -> mehd v1 (12 bytes) + trex, pssh inside moov
            val mvhdV1 = w8Mp4Box("mvhd", ByteArray(32).apply {
                this[0] = 1
                w8WriteBe32(this, 20, 1000)
                w8WriteBe64(this, 24, 5000L)
            })
            val mehdV1 = w8Mp4Box("mehd", ByteArray(12).apply {
                this[0] = 1
                w8WriteBe64(this, 4, 6000L)
            })
            val trex = w8Mp4Box("trex", ByteArray(24).apply {
                w8WriteBe32(this, 4, 1)
                w8WriteBe32(this, 8, 1)
                w8WriteBe32(this, 12, 1000)
            })
            val psshInMoov = w8Mp4Box("pssh", ByteArray(24).apply {
                this[0] = 0
                for (i in 0 until 16) this[4 + i] = (i + 1).toByte()
            })
            val moovV1 = w8Mp4Box("moov", w8Concat(mvhdV1, w8Mp4Box("mvex", w8Concat(mehdV1, trex)), psshInMoov))

            // sidx v1
            val sidxV1 = w8Mp4Box("sidx", ByteArray(40).apply {
                this[0] = 1
                w8WriteBe32(this, 4, 1)
                w8WriteBe32(this, 8, 1000)
                w8WriteBe64(this, 12, 0L)
                w8WriteBe64(this, 20, 0L)
                this[31] = 1 // refCount=1
                w8WriteBe32(this, 36, 1500) // subsegment duration
            })

            // moof with tfhd + tfdt v1 + trun (flags 0x01 | 0x04 | 0x100 | 0x200 | 0x400 | 0x800)
            val mfhd = w8Mp4Box("mfhd", ByteArray(8).apply { w8WriteBe32(this, 4, 1) })
            val tfhd = w8Mp4Box("tfhd", ByteArray(8).apply { w8WriteBe32(this, 4, 1) })
            val tfdtV1 = w8Mp4Box("tfdt", ByteArray(12).apply {
                this[0] = 1
                w8WriteBe64(this, 4, 1000L)
            })
            val trunFull = w8Mp4Box("trun", ByteArray(48).apply {
                this[1] = 0x00
                this[2] = 0x0F // 0x0100 | 0x0200 | 0x0400 | 0x0800
                this[3] = 0x05 // 0x01 | 0x04
                w8WriteBe32(this, 4, 2) // sampleCount = 2
                w8WriteBe32(this, 8, 0) // dataOffset
                w8WriteBe32(this, 12, 0) // firstSampleFlags
                // sample 1: dur=500, size=16, flags=0, cto=0
                w8WriteBe32(this, 16, 500)
                w8WriteBe32(this, 20, 16)
                w8WriteBe32(this, 24, 0)
                w8WriteBe32(this, 28, 0)
                // sample 2: dur=500, size=16, flags=0, cto=0
                w8WriteBe32(this, 32, 500)
                w8WriteBe32(this, 36, 16)
                w8WriteBe32(this, 40, 0)
                w8WriteBe32(this, 44, 0)
            })
            val moofFull = w8Mp4Box("moof", w8Concat(mfhd, w8Mp4Box("traf", w8Concat(tfhd, tfdtV1, trunFull))))
            val mdatBox64 = w8Mp4Box64("mdat", ByteArray(24) { it.toByte() })

            val fullSeg = w8Concat(moovV1, sidxV1, moofFull, mdatBox64)
            val splitAt = moovV1.size + 12
            val chunkA = fullSeg.copyOfRange(0, splitAt).joinToString(",") { (it.toInt() and 0xFF).toString() }
            val chunkB = fullSeg.copyOfRange(splitAt, fullSeg.size).joinToString(",") { (it.toInt() and 0xFF).toString() }

            // Also test size32 == 0L box + bad box (size < 8)
            val size0Box = byteArrayOf(0, 0, 0, 0, 'f'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte(), 'e'.code.toByte(), 1, 2)
            val badSmallBox = byteArrayOf(0, 0, 0, 3, 'b'.code.toByte(), 'a'.code.toByte(), 'd'.code.toByte(), '!'.code.toByte())
            val s0Literal = size0Box.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val badLiteral = badSmallBox.joinToString(",") { (it.toInt() and 0xFF).toString() }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="v" width="320" height="180" style="object-fit: cover"></video>
                  <video id="vFill" width="160" height="90" style="object-fit: fill"></video>
                  <script>
                    window.__w8 = {};
                    TimeRanges();
                    var te1 = new TrackEvent('addtrack', { track: { id: 't1' } });
                    var te2 = TrackEvent();
                    window.__w8.teOk = (te1.type === 'addtrack') && (te2.track === null);

                    var v = document.getElementById('v');
                    window.__w8.oobTracks = (v.audioTracks[99] === undefined) + '|' + (v.videoTracks[99] === undefined);

                    var ms = new MediaSource();
                    v.src = URL.createObjectURL(ms);
                    ms.addEventListener('sourceopen', function() {
                      var sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                      window.__w8.oobSb = (ms.sourceBuffers[-1] === undefined) + '|' + (ms.sourceBuffers[99] === undefined);

                      var subSrc = new Uint8Array([0, 0, $chunkA, 0, 0]);
                      var subView = subSrc.subarray(2, subSrc.length - 2);
                      sb.appendBuffer(subView);
                      sb.onupdateend = function() {
                        if (!window.__w8.step) {
                          window.__w8.step = 1;
                          sb.appendBuffer(new Uint8Array([$chunkB]));
                        } else if (window.__w8.step === 1) {
                          window.__w8.step = 2;
                          // Fallback duration from buffered ranges when ms.duration is NaN
                          window.__w8.durBeforeEnd = v.duration;
                          ms.endOfStream();
                          window.__w8.endedState = ms.readyState;
                          // appendBuffer when ended reopens MediaSource to 'open'
                          sb.appendBuffer([$s0Literal]);
                          window.__w8.reopened = ms.readyState;
                        } else if (window.__w8.step === 2) {
                          window.__w8.step = 3;
                          sb.appendBuffer(new Uint8Array([$badLiteral]).buffer);
                        } else if (window.__w8.step === 3) {
                          window.__w8.step = 4;
                          window.__w8.done = true;
                        }
                      };
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://mse-wave8-mp4.test/"
            )
            repeat(18) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("String(window.__w8.teOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w8.oobTracks").second).toEqual("true|true")
            expect(runtime.evaluateJavaScript("window.__w8.oobSb").second).toEqual("true|true")
            expect(runtime.evaluateJavaScript("window.__w8.endedState").second).toEqual("ended")
            expect(runtime.evaluateJavaScript("window.__w8.reopened").second).toEqual("open")
            expect(runtime.evaluateJavaScript("String(window.__w8.done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("Number(window.__w8.durBeforeEnd) > 0").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebM BlockGroup/float+double Duration parsing, keyframe slice seeking, and WebAudio/WavDecoder edges", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8MediaRuntime(jsErrors = jsErrors)
        try {
            val webmDouble = w8BuildWebmWithInfoAndClusters(use8ByteDuration = true)
            val webmFloat = w8BuildWebmWithInfoAndClusters(use8ByteDuration = false)
            val webmDoubleLiteral = webmDouble.joinToString(",") { (it.toInt() and 0xFF).toString() }
            val webmFloatLiteral = webmFloat.joinToString(",") { (it.toInt() and 0xFF).toString() }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="vw" width="320" height="180"></video>
                  <script>
                    window.__wm = {};
                    var vw = document.getElementById('vw');
                    var ms = new MediaSource();
                    vw.src = URL.createObjectURL(ms);
                    ms.addEventListener('sourceopen', function() {
                      var sb = ms.addSourceBuffer('video/webm; codecs="vp8"');
                      sb.appendBuffer(new Uint8Array([$webmDoubleLiteral]));
                      sb.onupdateend = function() {
                        if (!window.__wm.step) {
                          window.__wm.step = 1;
                          vw.currentTime = 1.6;
                          vw.currentTime = 0.2;
                          sb.appendBuffer(new Uint8Array([$webmFloatLiteral]));
                        } else {
                          window.__wm.done = true;
                        }
                      };
                    });

                    var a0 = new Audio();
                    var a1 = new Audio('nonexistent-audio.wav');
                    var octx = new OfflineAudioContext(1, 512, 44100);
                    var osc = octx.createOscillator();
                    var gain = octx.createGain();
                    osc.connect(gain);
                    gain.connect(octx.destination);
                    osc.start(0);
                    osc.stop(0.01);
                    var buf = octx.createBuffer(1, 64, 44100);
                    var bsrc = octx.createBufferSource();
                    bsrc.buffer = buf;
                    bsrc.connect(octx.destination);
                    bsrc.start(0);
                    var mes = octx.createMediaElementSource(a0);
                    mes.connect(octx.destination);
                    octx.startRendering().then(function(rendered) {
                      window.__wm.renderedLen = rendered.length;
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://mse-wave8-webm.test/"
            )
            repeat(12) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("String(window.__wm.done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__wm.renderedLen)").second).toEqual("512")

            // Direct Kotlin tests for WebWavDecoder 32-bit stereo, unsupported bit depth, and WebAudioEngine.pumpSamples
            val wav32 = w8BuildWavBytes(bitsPerSample = 32, channels = 2, frames = 8)
            val decoded = WebWavDecoder.decodeOrNull(wav32)
            expect(decoded).toBeNotNull()
            expect(decoded!!.channels).toEqual(2)
            expect(decoded.frameCount).toEqual(8)
            expect(decoded.durationSeconds > 0.0).toBe(true)
            expect(decoded.channelSamples(1).size).toEqual(8)

            val wav24 = w8BuildWavBytes(bitsPerSample = 24, channels = 1, frames = 4)
            expect(WebWavDecoder.decodeOrNull(wav24)?.frameCount).toEqual(4)

            val wav64 = w8BuildWavBytes(bitsPerSample = 64, channels = 1, frames = 4)
            expect(WebWavDecoder.decodeOrNull(wav64)).toBeNull()

            val engine = WebAudioEngine(44100.0)
            val analyser = engine.createAnalyser()
            val oscNode = engine.createOscillator()
            oscNode.start(0.0)
            oscNode.connect(analyser)
            engine.pumpSamples(128)
            oscNode.stop(0.0)
            engine.pumpSamples(128)
            engine.disposeAll()
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
