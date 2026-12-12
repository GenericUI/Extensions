package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private data class SetSourceCallWave47(
    val url: String,
    val seekOffsetSeconds: Double,
    val bytesSnapshot: ByteArray?
)

private class TrackingWave47VideoPlayer : MediaHeadlessBufferPlayer() {
    val setSourceCalls = ArrayList<SetSourceCallWave47>()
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
        setSourceCalls.add(SetSourceCallWave47(url, options.seekOffsetSeconds, bytes))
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

private fun concatWave47(vararg parts: ByteArray): ByteArray {
    val total = parts.sumOf { it.size }
    val out = ByteArray(total)
    var off = 0
    for (p in parts) {
        p.copyInto(out, off)
        off += p.size
    }
    return out
}

private fun ebmlVintSizeWave47(len: Int): ByteArray = when {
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

private fun ebmlElementWave47(idBytes: ByteArray, payload: ByteArray, explicitSizeBytes: ByteArray? = null): ByteArray {
    val sz = explicitSizeBytes ?: ebmlVintSizeWave47(payload.size)
    return concatWave47(idBytes, sz, payload)
}

private fun beUintBytesWave47(value: Long, byteLen: Int): ByteArray {
    val out = ByteArray(byteLen)
    for (i in 0 until byteLen) {
        val shift = (byteLen - 1 - i) * 8
        out[i] = ((value ushr shift) and 0xFFL).toByte()
    }
    return out
}

private fun buildWave47WebmInitSegment(): ByteArray {
    val ebmlVersion = ebmlElementWave47(byteArrayOf(0x42, 0x86.toByte()), byteArrayOf(0x01))
    val docType = ebmlElementWave47(byteArrayOf(0x42, 0x82.toByte()), "webm".encodeToByteArray())
    val ebmlHeader = ebmlElementWave47(
        byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
        concatWave47(ebmlVersion, docType)
    )

    val timecodeScale = ebmlElementWave47(
        byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()),
        beUintBytesWave47(1_000_000L, 4)
    )
    val info = ebmlElementWave47(
        byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
        timecodeScale
    )

    val trackNum = ebmlElementWave47(byteArrayOf(0xD7.toByte()), byteArrayOf(0x01))
    val trackType = ebmlElementWave47(byteArrayOf(0x83.toByte()), byteArrayOf(0x01))
    val codecId = ebmlElementWave47(byteArrayOf(0x86.toByte()), "V_VP9".encodeToByteArray())
    val trackEntry = ebmlElementWave47(
        byteArrayOf(0xAE.toByte()),
        concatWave47(trackNum, trackType, codecId)
    )
    val tracks = ebmlElementWave47(
        byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B),
        trackEntry
    )

    val unknownSizeVint = byteArrayOf(
        0x01,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )
    val segmentPrefixAndInit = ebmlElementWave47(
        byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67),
        concatWave47(info, tracks),
        explicitSizeBytes = unknownSizeVint
    )
    return concatWave47(ebmlHeader, segmentPrefixAndInit)
}

private fun buildWave47WebmCluster(
    timecodeMs: Long,
    relBlock1Ms: Int = 0,
    relBlock2Ms: Int = 2000
): ByteArray {
    val tcElem = ebmlElementWave47(byteArrayOf(0xE7.toByte()), beUintBytesWave47(timecodeMs, 2))
    fun simpleBlock(rel: Int): ByteArray = ebmlElementWave47(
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
    val payload = concatWave47(tcElem, simpleBlock(relBlock1Ms), simpleBlock(relBlock2Ms))
    return ebmlElementWave47(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), payload)
}

private fun toJsUint8ArrayWave47(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

private fun containsSubarrayWave47(haystack: ByteArray, needle: ByteArray): Boolean {
    if (needle.isEmpty() || needle.size > haystack.size) return false
    outer@ for (i in 0..(haystack.size - needle.size)) {
        for (j in needle.indices) {
            if (haystack[i + j] != needle[j]) continue@outer
        }
        return true
    }
    return false
}

private fun createWave47Runtime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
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
val mediaWave47WebmClusterRefeedAndOpenMseEofSuite: JestSuiteNode =
    jestSuite("MediaWave47WebmClusterRefeedAndOpenMseEofTest") {
        describe("Wave 47 open MSE EOF suppression and WebM keyframe-cluster re-feed") {

            it("openMediaSourceSuppressesPrematureEndedAndTriggersRefeed", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave47Runtime(jsErrors)
                val fakeDelegate = TrackingWave47VideoPlayer()
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body><div id=\"slot\"></div></body></html>",
                        "https://wave47-mse-eof.local/"
                    )
                    val doc = runtime.engine.document
                    val slot = doc.getElementById("slot")!!
                    val videoEl = doc.createElement("video").apply { setAttribute("id", "v") }
                    slot.appendChild(videoEl)
                    val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
                    runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)

                    val initBytes = buildWave47WebmInitSegment()
                    val cluster1 = buildWave47WebmCluster(timecodeMs = 0L, relBlock1Ms = 0, relBlock2Ms = 2000)
                    val cluster2 = buildWave47WebmCluster(timecodeMs = 4000L, relBlock1Ms = 0, relBlock2Ms = 2000)

                    runtime.evaluateJavaScript(
                        """
                        const v = document.getElementById('v');
                        window.__endedCount = 0;
                        v.addEventListener('ended', () => { window.__endedCount++; });
                        const ms = new MediaSource();
                        window.__ms = ms;
                        v.src = URL.createObjectURL(ms);
                        ms.addEventListener('sourceopen', () => {
                          const sb = ms.addSourceBuffer('video/webm; codecs="vp9"');
                          window.__sb = sb;
                          v.play();
                          sb.appendBuffer(${toJsUint8ArrayWave47(concatWave47(initBytes, cluster1))});
                        });
                        """.trimIndent()
                    )
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)
                    val playsAfterFirst = fakeDelegate.playCallCount
                    expect(playsAfterFirst >= 1).toBe(true)

                    // Append cluster2 while currentTime=0.0 (runway=4.0 > 2.5s -> throttled).
                    runtime.evaluateJavaScript("window.__sb.appendBuffer(${toJsUint8ArrayWave47(cluster2)});")
                    runtime.stepPeriodicTick(16f)
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)

                    // Player hits EOF of first assembled file while MediaSource.readyState == "open".
                    fakeDelegate.triggerEnded()
                    expect(runtime.evaluateJavaScript("document.getElementById('v').ended").second).toEqual("false")
                    expect(runtime.evaluateJavaScript("window.__endedCount").second).toEqual("0")

                    // Next periodic tick picks up pendingPlaybackFinishedRefeed, re-feeds cluster2, and resumes play.
                    runtime.stepPeriodicTick(16f)
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(2)
                    expect(fakeDelegate.playCallCount > playsAfterFirst).toBe(true)
                    expect(fakeDelegate.isPlaying()).toBe(true)
                    expect(runtime.evaluateJavaScript("document.getElementById('v').ended").second).toEqual("false")
                    expect(runtime.evaluateJavaScript("window.__endedCount").second).toEqual("0")
                } finally {
                    runtime.dispose()
                }
            }

            it("webmRefeedSlicesToKeyframeClusterWithZeroSeekAndTracksTimelineOffset", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave47Runtime(jsErrors)
                val fakeDelegate = TrackingWave47VideoPlayer()
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body><div id=\"slot\"></div></body></html>",
                        "https://wave47-mse-slice.local/"
                    )
                    val doc = runtime.engine.document
                    val slot = doc.getElementById("slot")!!
                    val videoEl = doc.createElement("video").apply { setAttribute("id", "v") }
                    slot.appendChild(videoEl)
                    val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
                    runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)

                    val initBytes = buildWave47WebmInitSegment()
                    val cluster1 = buildWave47WebmCluster(timecodeMs = 0L, relBlock1Ms = 0, relBlock2Ms = 2000)
                    val cluster2 = buildWave47WebmCluster(timecodeMs = 4000L, relBlock1Ms = 0, relBlock2Ms = 2000)
                    val cluster3 = buildWave47WebmCluster(timecodeMs = 8000L, relBlock1Ms = 0, relBlock2Ms = 2000)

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
                          sb.appendBuffer(${toJsUint8ArrayWave47(concatWave47(initBytes, cluster1))});
                        });
                        """.trimIndent()
                    )
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)
                    expect(fakeDelegate.setSourceCalls[0].seekOffsetSeconds).toEqual(0.0)

                    // Append Cluster 2 (4s..8s) and Cluster 3 (8s..12s).
                    runtime.evaluateJavaScript(
                        "window.__sb.appendBuffer(${toJsUint8ArrayWave47(concatWave47(cluster2, cluster3))});"
                    )
                    runtime.stepPeriodicTick(16f)
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)

                    // Advance simulated player clock to 3.85s (within 0.75s of Cluster 2 @ 4.0s).
                    fakeDelegate.simulatedCurrentTimeSec = 3.85
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(2)
                    val call2 = fakeDelegate.setSourceCalls[1]
                    // Must pass seekOffsetSeconds = 0.0 (start cleanly on Cluster 2 keyframe @ 4.0s).
                    expect(call2.seekOffsetSeconds).toEqual(0.0)
                    expect(runtime.evaluateJavaScript("document.getElementById('v').currentTime").second).toEqual("4")

                    val slicedBytes = call2.bytesSnapshot!!
                    // Starts with EBML magic 1A 45 DF A3
                    expect(slicedBytes.size > 16).toBe(true)
                    expect(slicedBytes[0].toInt() and 0xFF).toEqual(0x1A)
                    expect(slicedBytes[1].toInt() and 0xFF).toEqual(0x45)
                    expect(slicedBytes[2].toInt() and 0xFF).toEqual(0xDF)
                    expect(slicedBytes[3].toInt() and 0xFF).toEqual(0xA3)
                    // Cluster 1 skipped, Clusters 2 and 3 included
                    expect(containsSubarrayWave47(slicedBytes, cluster1)).toBe(false)
                    expect(containsSubarrayWave47(slicedBytes, cluster2)).toBe(true)
                    expect(containsSubarrayWave47(slicedBytes, cluster3)).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
