package com.nexustools.genericui.ext.webviewdevtools

/**
 * Frame budget, DOM, cache, and optional `-gpu` / `gpuprocess` telemetry snapshot for Performance view.
 */
data class DevToolsPerformanceSnapshot(
    val fps: Double = 0.0,
    val layoutMs: Double = 0.0,
    val paintMs: Double = 0.0,
    val compositeMs: Double = 0.0,
    val domNodeCount: Int = 0,
    val dirtyTileCount: Int = 0,
    val jsHeapBytes: Long = 0L,
    val cssRuleCount: Int = 0,
    val preprocessedScripts: Int = 0,
    val njsL1Hits: Long = 0L,
    val njsL2Hits: Long = 0L,
    val gpuActive: Boolean = false,
    val gpuMode: String = "UNATTACHED",
    val gpuBackend: String = "CPU",
    val gpuAdapter: String = "Software Rasterizer",
    val gpuVramBytes: Long = 0L,
    val gpuRestartCount: Int = 0,
    val workerCrashCount: Int = 0,
    val workerRestartCount: Int = 0
)
