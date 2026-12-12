package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private data class SetSourceCallWave72(
    val url: String,
    val seekOffsetSeconds: Double,
    val bytesSnapshot: ByteArray?
)

private class TrackingWave72VideoPlayer : MediaHeadlessBufferPlayer() {
    val setSourceCalls = ArrayList<SetSourceCallWave72>()
    var playCallCount: Int = 0
    var simulatedPlaying: Boolean = false
    var simulatedCurrentTimeSec: Double = 0.0
    var simulatedFrameVersion: Long = 1L
    private var capturedEndedListener: (() -> Unit)? = null

    override fun setSource(url: String, options: MediaSourceOptions) {
        val bytes = try {
            if (!url.startsWith("data:") && KNode.fs.existsSync(url)) {
                KNode.fs.readFileSync(url).toByteArray()
            } else null
        } catch (_: Throwable) {
            null
        }
        setSourceCalls.add(SetSourceCallWave72(url, options.seekOffsetSeconds, bytes))
        simulatedPlaying = false
        simulatedCurrentTimeSec = options.seekOffsetSeconds.coerceAtLeast(0.0)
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

    override fun seekTo(seconds: Double) {
        simulatedCurrentTimeSec = seconds.coerceAtLeast(0.0)
    }

    override fun isPlaying(): Boolean = simulatedPlaying

    override fun getCurrentTimeSeconds(): Double = simulatedCurrentTimeSec

    override val videoFrameVersion: Long
        get() = simulatedFrameVersion

    override fun setOnEnded(listener: (() -> Unit)?) {
        capturedEndedListener = listener
        super.setOnEnded(listener)
    }

    fun triggerEnded() {
        simulatedPlaying = false
        capturedEndedListener?.invoke()
    }
}

private fun concatWave72(vararg parts: ByteArray): ByteArray {
    val total = parts.sumOf { it.size }
    val out = ByteArray(total)
    var off = 0
    for (p in parts) {
        p.copyInto(out, off)
        off += p.size
    }
    return out
}

private fun ebmlVintSizeWave72(len: Int): ByteArray = when {
    len < 0x7F -> byteArrayOf((0x80 or len).toByte())
    len < 0x3FFF -> byteArrayOf(
        (0x40 or (len ushr 8)).toByte(),
        (len and 0xFF).toByte()
    )
    else -> byteArrayOf(
        (0x10 or (len ushr 24)).toByte(),
        ((len ushr 16) and 0xFF).toByte(),
        ((len ushr 8) and 0xFF).toByte(),
        (len and 0xFF).toByte()
    )
}

private fun ebmlElementWave72(idBytes: ByteArray, payload: ByteArray, explicitSizeBytes: ByteArray? = null): ByteArray {
    val sz = explicitSizeBytes ?: ebmlVintSizeWave72(payload.size)
    return concatWave72(idBytes, sz, payload)
}

private fun beUintBytesWave72(value: Long, byteLen: Int): ByteArray {
    val out = ByteArray(byteLen)
    for (i in 0 until byteLen) {
        val shift = (byteLen - 1 - i) * 8
        out[i] = ((value ushr shift) and 0xFFL).toByte()
    }
    return out
}

private fun buildWave72WebmInitSegment(): ByteArray {
    val ebmlVersion = ebmlElementWave72(byteArrayOf(0x42, 0x86.toByte()), byteArrayOf(0x01))
    val docType = ebmlElementWave72(byteArrayOf(0x42, 0x82.toByte()), "webm".encodeToByteArray())
    val ebmlHeader = ebmlElementWave72(
        byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
        concatWave72(ebmlVersion, docType)
    )

    val timecodeScale = ebmlElementWave72(
        byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()),
        beUintBytesWave72(1_000_000L, 4)
    )
    val info = ebmlElementWave72(
        byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
        timecodeScale
    )

    val trackNum = ebmlElementWave72(byteArrayOf(0xD7.toByte()), byteArrayOf(0x01))
    val trackType = ebmlElementWave72(byteArrayOf(0x83.toByte()), byteArrayOf(0x01))
    val codecId = ebmlElementWave72(byteArrayOf(0x86.toByte()), "V_VP9".encodeToByteArray())
    val trackEntry = ebmlElementWave72(
        byteArrayOf(0xAE.toByte()),
        concatWave72(trackNum, trackType, codecId)
    )
    val tracks = ebmlElementWave72(
        byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B),
        trackEntry
    )

    val unknownSizeVint = byteArrayOf(
        0x01,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )
    val segmentPrefixAndInit = ebmlElementWave72(
        byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67),
        concatWave72(info, tracks),
        explicitSizeBytes = unknownSizeVint
    )
    return concatWave72(ebmlHeader, segmentPrefixAndInit)
}

private fun buildWave72WebmCluster(
    timecodeMs: Long,
    relBlock1Ms: Int = 0,
    relBlock2Ms: Int = 2000
): ByteArray {
    val tcElem = ebmlElementWave72(byteArrayOf(0xE7.toByte()), beUintBytesWave72(timecodeMs, 2))
    fun simpleBlock(rel: Int): ByteArray = ebmlElementWave72(
        byteArrayOf(0xA3.toByte()),
        byteArrayOf(
            0x81.toByte(),
            ((rel ushr 8) and 0xFF).toByte(),
            (rel and 0xFF).toByte(),
            0x80.toByte(),
            0x11,
            0x22
        )
    )
    val payload = concatWave72(tcElem, simpleBlock(relBlock1Ms), simpleBlock(relBlock2Ms))
    return ebmlElementWave72(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), payload)
}

private fun toJsUint8ArrayWave72(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

private fun createWave72Runtime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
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
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val mediaWave72WebmAbsoluteTimecodeOffsetSuite: JestSuiteNode =
    jestSuite("MediaWave72WebmAbsoluteTimecodeOffsetTest") {
        describe("Wave 72 WebM sliced absolute timecode deduplication") {

            it("absoluteWebmDemuxerTimecodesAreNotDoubleCountedWithFedTimelineOffset", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave72Runtime(jsErrors)
                val fakeDelegate = TrackingWave72VideoPlayer()
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body><div id=\"slot\"></div></body></html>",
                        "https://wave72-abs-tc.local/"
                    )
                    val doc = runtime.engine.document
                    val slot = doc.getElementById("slot")!!
                    val videoEl = doc.createElement("video").apply { setAttribute("id", "v") }
                    slot.appendChild(videoEl)
                    val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
                    runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)

                    val initBytes = buildWave72WebmInitSegment()
                    val cluster1 = buildWave72WebmCluster(timecodeMs = 0L, relBlock2Ms = 2000)
                    val cluster2 = buildWave72WebmCluster(timecodeMs = 59100L, relBlock2Ms = 15000)
                    val cluster3 = buildWave72WebmCluster(timecodeMs = 62000L, relBlock2Ms = 15000)
                    val initialChunk = concatWave72(initBytes, cluster1)

                    runtime.evaluateJavaScript(
                        """
                        const v = document.getElementById('v');
                        const ms = new MediaSource();
                        window.__ms = ms;
                        v.src = URL.createObjectURL(ms);
                        ms.addEventListener('sourceopen', () => {
                          const sb = ms.addSourceBuffer('video/webm; codecs="vp9"');
                          window.__sb = sb;
                          v.play();
                          sb.appendBuffer(${toJsUint8ArrayWave72(initialChunk)});
                        });
                        """.trimIndent()
                    )
                    runtime.stepPeriodicTick(16f)
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)

                    // Append clusters starting at 59.1s and 62.0s, advance playback to 59.1s, then trigger refeed.
                    runtime.evaluateJavaScript(
                        "window.__sb.appendBuffer(${toJsUint8ArrayWave72(concatWave72(cluster2, cluster3))});"
                    )
                    fakeDelegate.simulatedCurrentTimeSec = 59.1
                    fakeDelegate.triggerEnded()
                    runtime.stepPeriodicTick(16f)

                    expect(fakeDelegate.setSourceCalls.size).toEqual(2)

                    // Simulate VLC reporting the preserved Matroska cluster timestamp (61.934s) directly.
                    fakeDelegate.simulatedCurrentTimeSec = 61.934
                    runtime.stepPeriodicTick(16f)

                    val reportedTime = runtime.evaluateJavaScript("Number(document.getElementById('v').currentTime);").second!!
                        .toDouble()
                    expect(abs(reportedTime - 61.934) < 0.05).toBe(true)

                    // Further progress continues tracking absolute demuxer timestamps without offset inflation.
                    fakeDelegate.simulatedCurrentTimeSec = 63.25
                    runtime.stepPeriodicTick(16f)
                    val laterTime = runtime.evaluateJavaScript("Number(document.getElementById('v').currentTime);").second!!
                        .toDouble()
                    expect(abs(laterTime - 63.25) < 0.05).toBe(true)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            it("zeroBasedDemuxerContinuesAddingFedTimelineOffset", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave72Runtime(jsErrors)
                val fakeDelegate = TrackingWave72VideoPlayer()
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body><div id=\"slot\"></div></body></html>",
                        "https://wave72-zero-based.local/"
                    )
                    val doc = runtime.engine.document
                    val slot = doc.getElementById("slot")!!
                    val videoEl = doc.createElement("video").apply { setAttribute("id", "v") }
                    slot.appendChild(videoEl)
                    val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
                    runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)

                    val initBytes = buildWave72WebmInitSegment()
                    val cluster1 = buildWave72WebmCluster(timecodeMs = 0L, relBlock2Ms = 2000)
                    val cluster2 = buildWave72WebmCluster(timecodeMs = 59100L, relBlock2Ms = 15000)
                    val cluster3 = buildWave72WebmCluster(timecodeMs = 62000L, relBlock2Ms = 15000)
                    val initialChunk = concatWave72(initBytes, cluster1)

                    runtime.evaluateJavaScript(
                        """
                        const v = document.getElementById('v');
                        const ms = new MediaSource();
                        window.__ms = ms;
                        v.src = URL.createObjectURL(ms);
                        ms.addEventListener('sourceopen', () => {
                          const sb = ms.addSourceBuffer('video/webm; codecs="vp9"');
                          window.__sb = sb;
                          v.play();
                          sb.appendBuffer(${toJsUint8ArrayWave72(initialChunk)});
                        });
                        """.trimIndent()
                    )
                    runtime.stepPeriodicTick(16f)
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)

                    runtime.evaluateJavaScript(
                        "window.__sb.appendBuffer(${toJsUint8ArrayWave72(concatWave72(cluster2, cluster3))});"
                    )
                    fakeDelegate.simulatedCurrentTimeSec = 59.1
                    fakeDelegate.triggerEnded()
                    runtime.stepPeriodicTick(16f)

                    expect(fakeDelegate.setSourceCalls.size).toEqual(2)

                    // Simulate a zero-based demuxer reporting slice-relative time (1.5s into the 59.1s slice).
                    fakeDelegate.simulatedCurrentTimeSec = 1.5
                    runtime.stepPeriodicTick(16f)

                    val reportedTime = runtime.evaluateJavaScript("Number(document.getElementById('v').currentTime);").second!!
                        .toDouble()
                    expect(abs(reportedTime - 60.6) < 0.05).toBe(true)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
