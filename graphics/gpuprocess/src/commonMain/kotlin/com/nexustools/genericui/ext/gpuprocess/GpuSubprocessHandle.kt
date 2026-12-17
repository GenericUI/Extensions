package com.nexustools.genericui.ext.gpuprocess

/**
 * Process lifecycle handle for an external desktop `-gpu` worker process.
 */
internal interface GpuSubprocessHandle {
    val pid: Long?
    fun isAlive(): Boolean
    fun kill()
}
