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

private data class SetSourceCallWave58(
    val url: String,
    val seekOffsetSeconds: Double,
    val bytesSnapshot: ByteArray?
)

private class TrackingWave58VideoPlayer : MediaHeadlessBufferPlayer() {
    val setSourceCalls = ArrayList<SetSourceCallWave58>()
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
        setSourceCalls.add(SetSourceCallWave58(url, options.seekOffsetSeconds, bytes))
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

private fun concatWave58(vararg parts: ByteArray): ByteArray {
    val total = parts.sumOf { it.size }
    val out = ByteArray(total)
    var off = 0
    for (p in parts) {
        p.copyInto(out, off)
        off += p.size
    }
    return out
}

private fun ebmlVintSizeWave58(len: Int): ByteArray = when {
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

private fun ebmlElementWave58(idBytes: ByteArray, payload: ByteArray, explicitSizeBytes: ByteArray? = null): ByteArray {
    val sz = explicitSizeBytes ?: ebmlVintSizeWave58(payload.size)
    return concatWave58(idBytes, sz, payload)
}

private fun beUintBytesWave58(value: Long, byteLen: Int): ByteArray {
    val out = ByteArray(byteLen)
    for (i in 0 until byteLen) {
        val shift = (byteLen - 1 - i) * 8
        out[i] = ((value ushr shift) and 0xFFL).toByte()
    }
    return out
}

private fun buildWave58WebmInitSegment(markerTag: String, widthPx: Long): ByteArray {
    val ebmlVersion = ebmlElementWave58(byteArrayOf(0x42, 0x86.toByte()), byteArrayOf(0x01))
    val docType = ebmlElementWave58(byteArrayOf(0x42, 0x82.toByte()), "webm".encodeToByteArray())
    val ebmlHeader = ebmlElementWave58(
        byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
        concatWave58(ebmlVersion, docType)
    )

    val timecodeScale = ebmlElementWave58(
        byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()),
        beUintBytesWave58(1_000_000L, 4)
    )
    val info = ebmlElementWave58(
        byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
        timecodeScale
    )

    val trackNum = ebmlElementWave58(byteArrayOf(0xD7.toByte()), byteArrayOf(0x01))
    val trackType = ebmlElementWave58(byteArrayOf(0x83.toByte()), byteArrayOf(0x01))
    val codecId = ebmlElementWave58(byteArrayOf(0x86.toByte()), "V_VP9".encodeToByteArray())
    val pixelWidth = ebmlElementWave58(byteArrayOf(0xB0.toByte()), beUintBytesWave58(widthPx, 2))
    val videoSettings = ebmlElementWave58(byteArrayOf(0xE0.toByte()), pixelWidth)
    val codecPriv = ebmlElementWave58(byteArrayOf(0x63, 0xA2.toByte()), markerTag.encodeToByteArray())
    val trackEntry = ebmlElementWave58(
        byteArrayOf(0xAE.toByte()),
        concatWave58(trackNum, trackType, codecId, codecPriv, videoSettings)
    )
    val tracks = ebmlElementWave58(
        byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B),
        trackEntry
    )

    val unknownSizeVint = byteArrayOf(
        0x01,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )
    val segmentPrefixAndInit = ebmlElementWave58(
        byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67),
        concatWave58(info, tracks),
        explicitSizeBytes = unknownSizeVint
    )
    return concatWave58(ebmlHeader, segmentPrefixAndInit)
}

private fun buildWave58WebmCluster(
    timecodeMs: Long,
    markerTag: String,
    relBlock1Ms: Int = 0,
    relBlock2Ms: Int = 5000
): ByteArray {
    val tcElem = ebmlElementWave58(byteArrayOf(0xE7.toByte()), beUintBytesWave58(timecodeMs, 2))
    val markerBytes = markerTag.encodeToByteArray()
    fun simpleBlock(rel: Int): ByteArray = ebmlElementWave58(
        byteArrayOf(0xA3.toByte()),
        concatWave58(
            byteArrayOf(
                0x81.toByte(),
                ((rel ushr 8) and 0xFF).toByte(),
                (rel and 0xFF).toByte(),
                0x80.toByte()
            ),
            markerBytes
        )
    )
    val payload = concatWave58(tcElem, simpleBlock(relBlock1Ms), simpleBlock(relBlock2Ms))
    return ebmlElementWave58(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), payload)
}

private fun toJsUint8ArrayWave58(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

private fun containsAsciiWave58(haystack: ByteArray, marker: String): Boolean {
    val needle = marker.encodeToByteArray()
    if (needle.isEmpty() || needle.size > haystack.size) return false
    outer@ for (i in 0..(haystack.size - needle.size)) {
        for (j in needle.indices) {
            if (haystack[i + j] != needle[j]) continue@outer
        }
        return true
    }
    return false
}

private fun createWave58Runtime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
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
val webMediaWave58WebmAbrInitSwitchSuite: JestSuiteNode =
    jestSuite("WebMediaWave58WebmAbrInitSwitchTest") {
        describe("Wave 58 multi-init-segment WebM ABR isolation and seek slicing") {

            it("splitsOutputAtAbrInitBoundaryAndSwitchesInitSegmentWhenSeekingOrFinishingSlice", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave58Runtime(jsErrors)
                val fakeDelegate = TrackingWave58VideoPlayer()
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body><div id=\"slot\"></div></body></html>",
                        "https://wave58-abr.local/"
                    )
                    val doc = runtime.engine.document
                    val slot = doc.getElementById("slot")!!
                    val videoEl = doc.createElement("video").apply { setAttribute("id", "v") }
                    slot.appendChild(videoEl)
                    val alienImpl = VideoPlayerAlienImpl(session = runtime.engine.session, delegateOverride = fakeDelegate)
                    runtime.engine.attachPluginAlienImpl(videoEl, alienImpl)

                    val init0 = buildWave58WebmInitSegment("INIT0", widthPx = 256L)
                    val c0 = buildWave58WebmCluster(0L, "C0")
                    val c1 = buildWave58WebmCluster(10_000L, "C1")
                    val init1 = buildWave58WebmInitSegment("INIT1", widthPx = 854L)
                    val c2 = buildWave58WebmCluster(20_000L, "C2")
                    val c3 = buildWave58WebmCluster(30_000L, "C3")

                    val combinedAbrStream = concatWave58(init0, c0, c1, init1, c2, c3)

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
                          sb.appendBuffer(${toJsUint8ArrayWave58(combinedAbrStream)});
                        });
                        """.trimIndent()
                    )
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)
                    val firstBytes = fakeDelegate.setSourceCalls[0].bytesSnapshot!!
                    // First feed stays strictly inside init segment 0 (stops before INIT1 / C2 / C3)
                    expect(containsAsciiWave58(firstBytes, "INIT0")).toBe(true)
                    expect(containsAsciiWave58(firstBytes, "C0")).toBe(true)
                    expect(containsAsciiWave58(firstBytes, "C1")).toBe(true)
                    expect(containsAsciiWave58(firstBytes, "INIT1")).toBe(false)
                    expect(containsAsciiWave58(firstBytes, "C2")).toBe(false)
                    expect(containsAsciiWave58(firstBytes, "C3")).toBe(false)

                    // Seek within init segment 0 (targetSec = 5.0 -> seeks smoothly in already-loaded INIT0 slice)
                    runtime.evaluateJavaScript("document.getElementById('v').currentTime = 5.0;")
                    expect(fakeDelegate.simulatedCurrentTimeSec).toEqual(5.0)
                    expect(fakeDelegate.setSourceCalls.size).toEqual(1)

                    // Reach end of INIT0 slice near targetSec = 22.0 and finish slice -> refeed switches to INIT1 (C2 @ 20s + C3)
                    fakeDelegate.simulatedCurrentTimeSec = 22.0
                    fakeDelegate.triggerEnded()
                    runtime.stepPeriodicTick(16f)
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(fakeDelegate.setSourceCalls.size).toEqual(2)
                    expect(fakeDelegate.setSourceCalls[1].seekOffsetSeconds).toEqual(0.0)
                    expect(runtime.evaluateJavaScript("document.getElementById('v').currentTime").second).toEqual("20")
                    val abrSwitchedBytes = fakeDelegate.setSourceCalls[1].bytesSnapshot!!
                    expect(containsAsciiWave58(abrSwitchedBytes, "INIT1")).toBe(true)
                    expect(containsAsciiWave58(abrSwitchedBytes, "C2")).toBe(true)
                    expect(containsAsciiWave58(abrSwitchedBytes, "C3")).toBe(true)
                    expect(containsAsciiWave58(abrSwitchedBytes, "INIT0")).toBe(false)
                    expect(containsAsciiWave58(abrSwitchedBytes, "C0")).toBe(false)
                    expect(containsAsciiWave58(abrSwitchedBytes, "C1")).toBe(false)
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
