package com.nexustools.genericui.ext.gpuprocess

/**
 * Resolves whether and how to launch the desktop `-gpu` subprocess on JVM Swing vs Native Desktop.
 */
internal expect object DesktopGpuProcessTarget {
    fun shouldLaunchSubprocess(config: GpuProcessConfig, transport: GpuProcessTransport): Boolean
    fun resolveCommandAndArgs(config: GpuProcessConfig, commonArgs: List<String>): Pair<String, List<String>>
}
