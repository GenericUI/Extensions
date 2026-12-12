package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave32MseRuntime(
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

private fun concatWave32(vararg parts: ByteArray): ByteArray {
    val total = parts.sumOf { it.size }
    val out = ByteArray(total)
    var off = 0
    for (p in parts) {
        p.copyInto(out, off)
        off += p.size
    }
    return out
}

private fun ebmlVintSizeWave32(len: Int): ByteArray = when {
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

private fun ebmlElementWave32(idBytes: ByteArray, payload: ByteArray, explicitSizeBytes: ByteArray? = null): ByteArray {
    val sz = explicitSizeBytes ?: ebmlVintSizeWave32(payload.size)
    return concatWave32(idBytes, sz, payload)
}

private fun beUintBytesWave32(value: Long, byteLen: Int): ByteArray {
    val out = ByteArray(byteLen)
    for (i in 0 until byteLen) {
        val shift = (byteLen - 1 - i) * 8
        out[i] = ((value ushr shift) and 0xFFL).toByte()
    }
    return out
}

private fun buildWave32WebmInitSegment(declaredSegmentSize: Long): ByteArray {
    val ebmlVersion = ebmlElementWave32(byteArrayOf(0x42, 0x86.toByte()), byteArrayOf(0x01))
    val docType = ebmlElementWave32(byteArrayOf(0x42, 0x82.toByte()), "webm".encodeToByteArray())
    val ebmlHeader = ebmlElementWave32(
        byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
        concatWave32(ebmlVersion, docType)
    )

    val timecodeScale = ebmlElementWave32(
        byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()),
        beUintBytesWave32(1_000_000L, 4)
    )
    val info = ebmlElementWave32(
        byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
        timecodeScale
    )

    val trackNum = ebmlElementWave32(byteArrayOf(0xD7.toByte()), byteArrayOf(0x01))
    val trackType = ebmlElementWave32(byteArrayOf(0x83.toByte()), byteArrayOf(0x01))
    val codecId = ebmlElementWave32(byteArrayOf(0x86.toByte()), "V_VP9".encodeToByteArray())
    val trackEntry = ebmlElementWave32(
        byteArrayOf(0xAE.toByte()),
        concatWave32(trackNum, trackType, codecId)
    )
    val tracks = ebmlElementWave32(
        byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B),
        trackEntry
    )

    val segPayload = concatWave32(info, tracks)
    val segDeclaredSizeVint = byteArrayOf(
        (0x10 or ((declaredSegmentSize ushr 24).toInt() and 0x0F)).toByte(),
        ((declaredSegmentSize ushr 16) and 0xFFL).toByte(),
        ((declaredSegmentSize ushr 8) and 0xFFL).toByte(),
        (declaredSegmentSize and 0xFFL).toByte()
    )
    val segmentPrefixAndInit = ebmlElementWave32(
        byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67),
        segPayload,
        explicitSizeBytes = segDeclaredSizeVint
    )
    return concatWave32(ebmlHeader, segmentPrefixAndInit)
}

private fun buildWave32WebmCluster(
    timecodeUnits: Long,
    relBlock1: Int,
    relBlock2: Int,
    unknownSize: Boolean = false
): ByteArray {
    val tcElem = ebmlElementWave32(byteArrayOf(0xE7.toByte()), beUintBytesWave32(timecodeUnits, 2))
    fun simpleBlock(rel: Int): ByteArray = ebmlElementWave32(
        byteArrayOf(0xA3.toByte()),
        byteArrayOf(
            0x81.toByte(),
            ((rel ushr 8) and 0xFF).toByte(),
            (rel and 0xFF).toByte(),
            0x80.toByte(),
            0x01,
            0x02
        )
    )
    val payload = concatWave32(tcElem, simpleBlock(relBlock1), simpleBlock(relBlock2))
    val sizeOverride = if (unknownSize) {
        byteArrayOf(
            0x01,
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
        )
    } else null
    return ebmlElementWave32(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75), payload, explicitSizeBytes = sizeOverride)
}

private fun toJsUint8ArrayWave32(bytes: ByteArray): String =
    bytes.joinToString(prefix = "new Uint8Array([", postfix = "])") { (it.toInt() and 0xFF).toString() }

@JestSuite
val mediaWebViewWave32WebmFiniteSegmentMseSuite: JestSuiteNode =
    jestSuite("MediaWebViewWave32WebmFiniteSegmentMseTest") {

        it("finiteDeclaredSegmentSizeStreamsTracksAndClustersAcrossAppends", timeoutMs = 25_000L) {
            val initBytes = buildWave32WebmInitSegment(declaredSegmentSize = 20_000_000L)
            val clustersChunk = concatWave32(
                buildWave32WebmCluster(timecodeUnits = 0L, relBlock1 = 0, relBlock2 = 500),
                buildWave32WebmCluster(timecodeUnits = 1000L, relBlock1 = 0, relBlock2 = 500)
            )

            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave32MseRuntime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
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
                          const sb = ms.addSourceBuffer('video/webm; codecs="vp9"');
                          window.__sb = sb;
                          window.__updates = 0;
                          sb.addEventListener('updateend', () => {
                            window.__updates++;
                            if (window.__updates === 1) {
                              sb.appendBuffer(${toJsUint8ArrayWave32(clustersChunk)});
                            }
                          });
                          sb.appendBuffer(${toJsUint8ArrayWave32(initBytes)});
                        });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave32-mse.local/finite-segment"
                )
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__updates").second).toEqual("2")
                expect(runtime.evaluateJavaScript("window.__sb.buffered.length >= 1").second).toEqual("true")
                expect(runtime.evaluateJavaScript("window.__sb.buffered.end(0) >= 1").second).toEqual("true")
                expect(runtime.evaluateJavaScript("document.getElementById('v').buffered.length >= 1").second).toEqual("true")

                val diagLogs = consoleLogs.filter { it.contains("[MediaDiag]") }
                expect(diagLogs.any {
                    it.contains("appendBuffer") &&
                        it.contains("tracks=1") &&
                        it.contains("ebmlClusters=2")
                }).toBe(true)
                expect(diagLogs.any {
                    it.contains("feedAssembledMediaToPlayer") &&
                        it.contains("ext=webm")
                }).toBe(true)
            } finally {
                runtime.dispose()
            }
        }

        it("unknownSizeClusterFollowedBySecondClusterBothParseAndBuffer", timeoutMs = 25_000L) {
            val initBytes = buildWave32WebmInitSegment(declaredSegmentSize = 20_000_000L)
            val clustersChunk = concatWave32(
                buildWave32WebmCluster(timecodeUnits = 0L, relBlock1 = 0, relBlock2 = 400, unknownSize = true),
                buildWave32WebmCluster(timecodeUnits = 1000L, relBlock1 = 0, relBlock2 = 500, unknownSize = false)
            )
            val combined = concatWave32(initBytes, clustersChunk)

            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave32MseRuntime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml(
                    """
                    <html><body>
                      <video id="v" width="320" height="240"></video>
                      <script>
                        const v = document.getElementById('v');
                        const ms = new MediaSource();
                        v.src = URL.createObjectURL(ms);
                        ms.addEventListener('sourceopen', () => {
                          const sb = ms.addSourceBuffer('video/webm; codecs="vp9"');
                          window.__sb = sb;
                          sb.appendBuffer(${toJsUint8ArrayWave32(combined)});
                        });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave32-mse.local/unknown-cluster"
                )
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__sb.buffered.length >= 1").second).toEqual("true")
                expect(runtime.evaluateJavaScript("window.__sb.buffered.end(window.__sb.buffered.length - 1) >= 1.5").second).toEqual("true")

                val diagLogs = consoleLogs.filter { it.contains("[MediaDiag]") }
                expect(diagLogs.any {
                    it.contains("appendBuffer") &&
                        it.contains("tracks=1") &&
                        it.contains("ebmlClusters=2")
                }).toBe(true)
            } finally {
                runtime.dispose()
            }
        }
    }
