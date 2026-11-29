package com.nexustools.genericui.ext.gpuprocess

/**
 * Platform factory creating the default [GpuProcessTransport] (`knode:ipc` on system targets,
 * in-memory on web).
 */
expect object PlatformGpuProcessTransportFactory {
    val isIpcSupported: Boolean
    fun createTransport(): GpuProcessTransport
}
