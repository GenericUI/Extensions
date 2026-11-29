package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.knode.codecs.BinaryValue
import kotlin.time.TimeSource

/**
 * Implements CDP `Performance.enable`, `Performance.disable`, and `Performance.getMetrics`,
 * collecting worker FPS, layout/paint/composite timings, DOM node counts, dirty tile counts,
 * and CSS/NJS cache statistics without any JVM-only APIs.
 */
internal class DevToolsPerformanceDomain(
    private val engine: WebAlienDocumentEngine,
    private val nodeRegistry: DevToolsNodeRegistry,
    private val preprocessedCacheCountProvider: () -> Int,
    private val njsCacheStatsProvider: () -> Pair<Long, Long>
) {
    var enabled: Boolean = false
        private set

    private val startMark = TimeSource.Monotonic.markNow()
    private var lastFrameMark: TimeSource.Monotonic.ValueTimeMark? = null
    private var frameCount: Long = 0L
    private var smoothedFps: Double = 60.0
    private var lastLayoutMs: Double = 0.0
    private var lastPaintMs: Double = 0.0
    private var lastCompositeMs: Double = 0.0
    private var lastDirtyTileCount: Int = 0

    fun recordFrameTiming(
        layoutMs: Double = lastLayoutMs,
        paintMs: Double = lastPaintMs,
        compositeMs: Double = lastCompositeMs,
        dirtyTiles: Int = lastDirtyTileCount
    ) {
        val now = TimeSource.Monotonic.markNow()
        val prev = lastFrameMark
        lastFrameMark = now
        frameCount++
        if (prev != null) {
            val dtMs = (now - prev).inWholeMicroseconds / 1000.0
            if (dtMs in 1.0..1000.0) {
                val instantFps = (1000.0 / dtMs).coerceIn(1.0, 240.0)
                smoothedFps = smoothedFps * 0.75 + instantFps * 0.25
            }
        }
        lastLayoutMs = layoutMs
        lastPaintMs = paintMs
        lastCompositeMs = compositeMs
        lastDirtyTileCount = dirtyTiles
    }

    fun handle(method: String, @Suppress("UNUSED_PARAMETER") params: BinaryValue): BinaryValue = when (method) {
        "Performance.enable" -> {
            enabled = true
            BinaryValue.ofObject(emptyMap())
        }
        "Performance.disable" -> {
            enabled = false
            BinaryValue.ofObject(emptyMap())
        }
        "Performance.getMetrics" -> getMetrics()
        else -> BinaryValue.Null
    }

    private fun getMetrics(): BinaryValue {
        val domNodes = nodeRegistry.countDomNodes(engine.document)
        val dirtyRegions = engine.session.repaintManager.lastRepaintedRegions.size
        val repaintFrames = engine.session.repaintManager.repaintFrameCount
        val cssRules = engine.document.styleSheets.sumOf { it.rules.size }
        val (l1Hits, l2Hits) = njsCacheStatsProvider()
        val uptimeSec = startMark.elapsedNow().inWholeMilliseconds / 1000.0

        val metrics = listOf(
            metric("FPS", smoothedFps),
            metric("Timestamp", uptimeSec),
            metric("Frames", frameCount.toDouble()),
            metric("LayoutDuration", lastLayoutMs),
            metric("PaintDuration", lastPaintMs),
            metric("CompositeDuration", lastCompositeMs),
            metric("Nodes", domNodes.toDouble()),
            metric("DirtyTileCount", maxOf(lastDirtyTileCount, dirtyRegions).toDouble()),
            metric("RepaintFrames", repaintFrames.toDouble()),
            metric("CssRuleCount", cssRules.toDouble()),
            metric("PreprocessedScripts", preprocessedCacheCountProvider().toDouble()),
            metric("NjsCacheL1Hits", l1Hits.toDouble()),
            metric("NjsCacheL2Hits", l2Hits.toDouble()),
            metric("JSHeapUsedSize", (domNodes * 1024L + preprocessedCacheCountProvider() * 8192L).toDouble())
        )
        return BinaryValue.ofObject(mapOf("metrics" to BinaryValue.ofArray(metrics)))
    }

    private fun metric(name: String, value: Double): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "name" to BinaryValue.ofString(name),
            "value" to BinaryValue.ofDouble(value)
        )
    )
}
