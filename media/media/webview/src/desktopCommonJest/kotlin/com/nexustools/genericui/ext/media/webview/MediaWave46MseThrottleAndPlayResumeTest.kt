package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class TrackingWave46VideoPlayer : MediaHeadlessBufferPlayer() {
    val setSourceCalls = ArrayList<String>()
    var playCallCount: Int = 0
    var simulatedPlaying: Boolean = false
    var simulatedCurrentTimeSec: Double = 0.0
    var simulatedFrameVersion: Long = 1L

    override fun setSource(url: String, options: MediaSourceOptions) {
        setSourceCalls.add(url)
        // Mirror SwingVideoPlayerImpl.setSource resetting active playback before play() is invoked again.
        simulatedPlaying = false
        super.setSource(url, options)
    }

    override fun play() {
        playCallCount++
        simulatedPlaying = true
    }

    override fun pause() {
        simulatedPlaying = false
    }

    override fun stop() {
        simulatedPlaying = false
        simulatedCurrentTimeSec = 0.0
    }

    override fun isPlaying(): Boolean = simulatedPlaying

    override fun getCurrentTimeSeconds(): Double = simulatedCurrentTimeSec

    override val videoFrameVersion: Long
        get() = simulatedFrameVersion
}

private fun mp4BoxWave46(type: String, payload: ByteArray): ByteArray {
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

private fun writeBe32Wave46(dst: ByteArray, offset: Int, value: Int) {
    dst[offset] = ((value ushr 24) and 0xFF).toByte()
    dst[offset + 1] = ((value ushr 16) and 0xFF).toByte()
    dst[offset + 2] = ((value ushr 8) and 0xFF).toByte()
    dst[offset + 3] = (value and 0xFF).toByte()
}

private fun concatBytesWave46(vararg chunks: ByteArray): ByteArray {
    val total = chunks.sumOf { it.size }
    val out = ByteArray(total)
    var off = 0
    for (c in chunks) {
        c.copyInto(out, off)
        off += c.size
    }
    return out
}

private fun buildWave46Fmp4InitSegment(
    trackId: Int = 1,
    timescale: Int = 90000,
    width: Int = 320,
    height: Int = 240
): ByteArray {
    val ftyp = mp4BoxWave46("ftyp", ByteArray(8).apply {
        "isom".forEachIndexed { idx, c -> this[idx] = c.code.toByte() }
        writeBe32Wave46(this, 4, 512)
    })
    val mvhd = mp4BoxWave46("mvhd", ByteArray(100).apply {
        this[0] = 0
        writeBe32Wave46(this, 12, 1000)
        writeBe32Wave46(this, 16, 0)
    })
    val trex = mp4BoxWave46("trex", ByteArray(24).apply {
        writeBe32Wave46(this, 4, trackId)
        writeBe32Wave46(this, 8, 1)
        writeBe32Wave46(this, 12, 3000)
    })
    val mvex = mp4BoxWave46("mvex", trex)
    val tkhd = ByteArray(84).apply {
        this[0] = 0
        writeBe32Wave46(this, 12, trackId)
        writeBe32Wave46(this, 76, width shl 16)
        writeBe32Wave46(this, 80, height shl 16)
    }
    val mdhd = ByteArray(24).apply {
        this[0] = 0
        writeBe32Wave46(this, 12, timescale)
        writeBe32Wave46(this, 16, 0)
        this[20] = 0x15
        this[21] = 0xC7.toByte()
    }
    val hdlr = ByteArray(25).apply {
        "vide".forEachIndexed { idx, c -> this[8 + idx] = c.code.toByte() }
    }
    val mdia = mp4BoxWave46("mdia", concatBytesWave46(mp4BoxWave46("mdhd", mdhd), mp4BoxWave46("hdlr", hdlr)))
    val trak = mp4BoxWave46("trak", concatBytesWave46(mp4BoxWave46("tkhd", tkhd), mdia))
    return concatBytesWave46(ftyp, mp4BoxWave46("moov", concatBytesWave46(mvhd, mvex, trak)))
}

private fun buildWave46Fmp4MediaSegment(
    seqNumber: Int,
    trackId: Int,
    baseMediaDecodeTimeTicks: Int,
    sampleCount: Int,
    sampleDurationTicks: Int
): ByteArray {
    val mfhd = mp4BoxWave46("mfhd", ByteArray(8).apply {
        writeBe32Wave46(this, 4, seqNumber)
    })
    val tfhd = mp4BoxWave46("tfhd", ByteArray(12).apply {
        this[3] = 0x08
        writeBe32Wave46(this, 4, trackId)
        writeBe32Wave46(this, 8, sampleDurationTicks)
    })
    val tfdt = mp4BoxWave46("tfdt", ByteArray(8).apply {
        this[0] = 0
        writeBe32Wave46(this, 4, baseMediaDecodeTimeTicks)
    })
    val trun = mp4BoxWave46("trun", ByteArray(8).apply {
        writeBe32Wave46(this, 4, sampleCount)
    })
    val traf = mp4BoxWave46("traf", concatBytesWave46(tfhd, tfdt, trun))
    val moof = mp4BoxWave46("moof", concatBytesWave46(mfhd, traf))
    val mdat = mp4BoxWave46("mdat", ByteArray(64) { it.toByte() })
    return concatBytesWave46(moof, mdat)
}

private fun toJsUint8ArrayLiteralWave46(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

@JestSuite
val mediaWave46MseThrottleAndPlayResumeSuite: JestSuiteNode =
    jestSuite("MediaWave46MseThrottleAndPlayResumeTest") {
        describe("Wave 46 MSE re-feed runway throttling and unconditional play resume") {

            it("throttlesIncrementalRefeedWithAmpleRunwayAndResumesPlayWhenRunwayLow", timeoutMs = 25_000L) {
                SystemKNodeBootstrap.ensureDefaultModulesRegistered()
                MediaWebViewExtension.register()
                MediaWebViewFeaturePlugin.registerAlienExtensions()

                val jsErrors = ArrayList<String>()
                val runtime = WebViewWorkerRuntime(
                    initialWidth = 800,
                    initialHeight = 600,
                    enableJavaScript = true,
                    allowFileAccess = false,
                    capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true),
                    userAgentOverride = null,
                    onConsoleMessage = { _, _, _, _ -> },
                    onJavaScriptError = { err -> jsErrors.add(err) },
                    onPageFinished = { _, _, _ -> },
                    onWebMessageToHost = { },
                    onHostBridgeCall = { _, _ -> "" },
                    njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
                )

                val fakeDelegate = TrackingWave46VideoPlayer()
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body><div id=\"slot\"></div></body></html>",
                        "https://wave46-mse.local/"
                    )
                    val doc = runtime.engine.document
                    val slot = doc.getElementById("slot")!!
                    val videoEl = doc.createElement("video").apply { setAttribute("id", "v") }
                    slot.appendChild(videoEl)
                    val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
                    runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)

                    val initBytes = buildWave46Fmp4InitSegment(trackId = 1, timescale = 90000)
                    // 120 samples * 3000 ticks / 90000 timescale = 4.0 seconds (> 2.5s runway threshold)
                    val seg1 = buildWave46Fmp4MediaSegment(
                        seqNumber = 1,
                        trackId = 1,
                        baseMediaDecodeTimeTicks = 0,
                        sampleCount = 120,
                        sampleDurationTicks = 3000
                    )
                    val seg2 = buildWave46Fmp4MediaSegment(
                        seqNumber = 2,
                        trackId = 1,
                        baseMediaDecodeTimeTicks = 360000,
                        sampleCount = 120,
                        sampleDurationTicks = 3000
                    )
                    val firstChunk = concatBytesWave46(initBytes, seg1)

                    runtime.evaluateJavaScript(
                        """
                        const v = document.getElementById('v');
                        const ms = new MediaSource();
                        window.__ms = ms;
                        v.src = URL.createObjectURL(ms);
                        ms.addEventListener('sourceopen', () => {
                          const sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                          window.__sb = sb;
                          v.play();
                          sb.appendBuffer(${toJsUint8ArrayLiteralWave46(firstChunk)});
                        });
                        """.trimIndent()
                    )
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)
                    val playsAfterFirst = fakeDelegate.playCallCount
                    expect(playsAfterFirst >= 1).toBe(true)
                    expect(fakeDelegate.isPlaying()).toBe(true)

                    // Append seg2 while currentTime=0.0 and fed runway=4.0s (> 2.5s): must throttle re-feed.
                    runtime.evaluateJavaScript("window.__sb.appendBuffer(${toJsUint8ArrayLiteralWave46(seg2)});")
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)

                    // Advance playback so remaining runway = 4.0 - 2.0 = 2.0s (<= 2.5s) and pump periodic tick.
                    fakeDelegate.simulatedCurrentTimeSec = 2.0
                    runtime.stepPeriodicTick(16f)

                    expect(fakeDelegate.setSourceCalls.size).toEqual(2)
                    expect(fakeDelegate.playCallCount > playsAfterFirst).toBe(true)
                    expect(fakeDelegate.isPlaying()).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
