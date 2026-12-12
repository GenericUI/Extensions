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

private fun createWave13MseRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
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
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun mp4BoxWave13(type: String, payload: ByteArray): ByteArray {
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

private fun writeBe32Wave13(dst: ByteArray, offset: Int, value: Int) {
    dst[offset] = ((value ushr 24) and 0xFF).toByte()
    dst[offset + 1] = ((value ushr 16) and 0xFF).toByte()
    dst[offset + 2] = ((value ushr 8) and 0xFF).toByte()
    dst[offset + 3] = (value and 0xFF).toByte()
}

private fun concatBytesWave13(vararg chunks: ByteArray): ByteArray {
    val total = chunks.sumOf { it.size }
    val out = ByteArray(total)
    var off = 0
    for (c in chunks) {
        c.copyInto(out, off)
        off += c.size
    }
    return out
}

private fun buildWave13Fmp4InitSegment(
    trackId: Int = 1,
    timescale: Int = 90000,
    width: Int = 320,
    height: Int = 240
): ByteArray {
    val ftyp = mp4BoxWave13("ftyp", ByteArray(8).apply {
        "isom".forEachIndexed { idx, c -> this[idx] = c.code.toByte() }
        writeBe32Wave13(this, 4, 512)
    })
    val mvhd = mp4BoxWave13("mvhd", ByteArray(100).apply {
        this[0] = 0
        writeBe32Wave13(this, 12, 1000)
        writeBe32Wave13(this, 16, 0)
    })
    val trex = mp4BoxWave13("trex", ByteArray(24).apply {
        writeBe32Wave13(this, 4, trackId)
        writeBe32Wave13(this, 8, 1)
        writeBe32Wave13(this, 12, 3000)
    })
    val mvex = mp4BoxWave13("mvex", trex)
    val tkhd = ByteArray(84).apply {
        this[0] = 0
        writeBe32Wave13(this, 12, trackId)
        writeBe32Wave13(this, 76, width shl 16)
        writeBe32Wave13(this, 80, height shl 16)
    }
    val mdhd = ByteArray(24).apply {
        this[0] = 0
        writeBe32Wave13(this, 12, timescale)
        writeBe32Wave13(this, 16, 0)
        this[20] = 0x15
        this[21] = 0xC7.toByte()
    }
    val hdlr = ByteArray(25).apply {
        "vide".forEachIndexed { idx, c -> this[8 + idx] = c.code.toByte() }
    }
    val mdia = mp4BoxWave13("mdia", concatBytesWave13(mp4BoxWave13("mdhd", mdhd), mp4BoxWave13("hdlr", hdlr)))
    val trak = mp4BoxWave13("trak", concatBytesWave13(mp4BoxWave13("tkhd", tkhd), mdia))
    return concatBytesWave13(ftyp, mp4BoxWave13("moov", concatBytesWave13(mvhd, mvex, trak)))
}

private fun buildWave13Fmp4MediaSegment(
    seqNumber: Int,
    trackId: Int,
    baseMediaDecodeTimeTicks: Int,
    sampleCount: Int,
    sampleDurationTicks: Int
): ByteArray {
    val mfhd = mp4BoxWave13("mfhd", ByteArray(8).apply {
        writeBe32Wave13(this, 4, seqNumber)
    })
    val tfhd = mp4BoxWave13("tfhd", ByteArray(12).apply {
        this[3] = 0x08
        writeBe32Wave13(this, 4, trackId)
        writeBe32Wave13(this, 8, sampleDurationTicks)
    })
    val tfdt = mp4BoxWave13("tfdt", ByteArray(8).apply {
        this[0] = 0
        writeBe32Wave13(this, 4, baseMediaDecodeTimeTicks)
    })
    val trun = mp4BoxWave13("trun", ByteArray(8).apply {
        writeBe32Wave13(this, 4, sampleCount)
    })
    val traf = mp4BoxWave13("traf", concatBytesWave13(tfhd, tfdt, trun))
    val moof = mp4BoxWave13("moof", concatBytesWave13(mfhd, traf))
    val mdat = mp4BoxWave13("mdat", ByteArray(64) { it.toByte() })
    return concatBytesWave13(moof, mdat)
}

private fun toJsUint8ArrayLiteralWave13(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

@JestSuite
val mediaWebViewWave13MseFirstSegmentFeedSuite: JestSuiteNode =
    jestSuite("MediaWebViewWave13MseFirstSegmentFeedTest") {

        it("singleCombinedMoovMoofMdatAppendFeedsPlayerImmediatelyAndEmitsMediaDiagTelemetry", timeoutMs = 25_000L) {
            val initBytes = buildWave13Fmp4InitSegment(trackId = 1, timescale = 90000, width = 320, height = 240)
            val seg1 = buildWave13Fmp4MediaSegment(
                seqNumber = 1,
                trackId = 1,
                baseMediaDecodeTimeTicks = 0,
                sampleCount = 60,
                sampleDurationTicks = 3000
            )
            val seg2 = buildWave13Fmp4MediaSegment(
                seqNumber = 2,
                trackId = 1,
                baseMediaDecodeTimeTicks = 180000,
                sampleCount = 60,
                sampleDurationTicks = 3000
            )
            val combinedFirstSegment = concatBytesWave13(initBytes, seg1)

            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val prevFactory = GenericUI.activeFactory
            val runtime = createWave13MseRuntime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                MediaExtension.resetProvidersForTest()
                MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
                runtime.loadHtml(
                    """
                    <html><body>
                      <video id="v" width="320" height="240"></video>
                      <script>
                        const v = document.getElementById('v');
                        const ms = new MediaSource();
                        window.__ms = ms;
                        v.src = URL.createObjectURL(ms);
                        ms.addEventListener('sourceopen', () => {
                          const sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                          window.__sb = sb;
                          sb.addEventListener('updateend', () => {
                            if (!window.__firstDone) {
                              window.__firstDone = true;
                              window.__afterFirst = {
                                msState: ms.readyState,
                                readyState: v.readyState,
                                paused: v.paused,
                                videoWidth: v.videoWidth,
                                videoHeight: v.videoHeight,
                                bufferedEnd: v.buffered.length > 0 ? v.buffered.end(0) : -1
                              };
                            }
                          });
                          v.play();
                          sb.appendBuffer(${toJsUint8ArrayLiteralWave13(combinedFirstSegment)});
                        });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave13-mse.local/"
                )
                runtime.stepPeriodicTick(16f)

                val vidEl = runtime.engine.document.getElementById("v")!!
                val playerImpl = WebMediaElementController.getAttachedVideoPlayerImpl(vidEl)!!

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__afterFirst.msState").second).toEqual("open")
                expect(runtime.evaluateJavaScript("window.__afterFirst.readyState").second).toEqual("4")
                expect(runtime.evaluateJavaScript("window.__afterFirst.paused").second).toEqual("false")
                expect(runtime.evaluateJavaScript("window.__afterFirst.videoWidth").second).toEqual("320")
                expect(runtime.evaluateJavaScript("window.__afterFirst.videoHeight").second).toEqual("240")
                expect(runtime.evaluateJavaScript("window.__afterFirst.bufferedEnd").second).toEqual("2")

                expect(playerImpl.isMediaReady()).toBe(true)
                expect(playerImpl.isPlaying()).toBe(true)

                val diagLogs = consoleLogs.filter { it.contains("[MediaDiag]") }
                expect(diagLogs.any { it.contains("attachMediaElement") && it.contains("delegate=") }).toBe(true)
                expect(diagLogs.any { it.contains("addSourceBuffer") && it.contains("mime=video/mp4; codecs=\"avc1.42E01E\"") }).toBe(true)
                expect(diagLogs.any {
                    it.contains("appendBuffer") &&
                        it.contains("hasMoov=true") &&
                        it.contains("hasMoof=true") &&
                        it.contains("hasMdat=true")
                }).toBe(true)
                expect(diagLogs.any {
                    it.contains("feedAssembledMediaToPlayer") &&
                        it.contains("ext=mp4") &&
                        it.contains("natural=320x240")
                }).toBe(true)

                // A single subsequent small segment (< 64 KB) must also feed incrementally (MIN_SEGMENTS=1)
                val feedCountBefore = diagLogs.count { it.contains("feedAssembledMediaToPlayer") }
                runtime.evaluateJavaScript("window.__sb.appendBuffer(${toJsUint8ArrayLiteralWave13(seg2)});")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("document.getElementById('v').duration").second).toEqual("4")
                val feedCountAfter = consoleLogs.count { it.contains("[MediaDiag] feedAssembledMediaToPlayer") }
                expect(feedCountAfter > feedCountBefore).toBe(true)
                // appendBuffer diag should only emit once per SourceBuffer
                expect(consoleLogs.count { it.contains("[MediaDiag] appendBuffer") }).toEqual(1)
            } finally {
                runtime.dispose()
                MediaExtension.resetProvidersForTest()
                GenericUI.activeFactory = prevFactory
            }
        }

        it("mediaSourceIsTypeSupportedCoversAllStandardMp4AndWebmCodecs", timeoutMs = 20_000L) {
            val expectedSupported = listOf(
                "video/mp4; codecs=\"avc1.42E01E\"",
                "video/mp4; codecs=\"avc1.640028, mp4a.40.2\"",
                "video/mp4; codecs=\"avc3.42E01E\"",
                "video/mp4; codecs=\"av01.0.04M.08\"",
                "video/mp4; codecs=\"av01.0.08M.10, opus\"",
                "video/mp4; codecs=\"hev1.1.6.L93.B0\"",
                "video/mp4; codecs=\"hvc1.1.6.L93.B0\"",
                "video/mp4; codecs=\"mp4v.20.9\"",
                "video/webm; codecs=\"vp8\"",
                "video/webm; codecs=\"vp9\"",
                "video/webm; codecs=\"vp8, vorbis\"",
                "video/webm; codecs=\"vp9, opus\"",
                "video/webm; codecs=\"vp09.00.10.08\"",
                "video/webm; codecs=\"vp09.00.41.08.01.01.01.01.00, opus\"",
                "video/webm; codecs=\"av01.0.04M.08\"",
                "audio/mp4; codecs=\"mp4a.40.2\"",
                "audio/mp4; codecs=\"mp4a.40.5\"",
                "audio/mp4; codecs=\"opus\"",
                "audio/mp4; codecs=\"flac\"",
                "audio/webm; codecs=\"opus\"",
                "audio/webm; codecs=\"vorbis\""
            )
            val expectedUnsupported = listOf(
                "video/mp4",
                "audio/mp4",
                "video/webm",
                "audio/webm",
                "video/mp4; codecs=\"bogus\"",
                "audio/webm; codecs=\"vp9\"",
                "audio/mp4; codecs=\"avc1.42E01E\""
            )

            for (mime in expectedSupported) {
                expect(WebMediaCodecCapabilities.isMseTypeSupported(mime)).toBe(true)
            }
            for (mime in expectedUnsupported) {
                expect(WebMediaCodecCapabilities.isMseTypeSupported(mime)).toBe(false)
            }

            val jsErrors = ArrayList<String>()
            val prevFactory = GenericUI.activeFactory
            val runtime = createWave13MseRuntime(jsErrors = jsErrors)
            try {
                runtime.loadHtml("<html><body></body></html>", "https://wave13-codecs.local/")
                for (mime in expectedSupported) {
                    val escaped = mime.replace("\\", "\\\\").replace("'", "\\'")
                    val supported = runtime.evaluateJavaScript("MediaSource.isTypeSupported('$escaped')").second
                    expect(supported).toEqual("true")
                }
                for (mime in expectedUnsupported) {
                    val escaped = mime.replace("\\", "\\\\").replace("'", "\\'")
                    val supported = runtime.evaluateJavaScript("MediaSource.isTypeSupported('$escaped')").second
                    expect(supported).toEqual("false")
                }
                expect(jsErrors).toEqual(emptyList<String>())
            } finally {
                runtime.dispose()
                GenericUI.activeFactory = prevFactory
            }
        }
    }
