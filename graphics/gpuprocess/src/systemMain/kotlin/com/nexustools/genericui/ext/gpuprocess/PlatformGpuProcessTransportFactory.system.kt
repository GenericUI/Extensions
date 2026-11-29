package com.nexustools.genericui.ext.gpuprocess

/**
 * `systemMain` transport factory backed by `knode:extensions:ipc` ([KNodeGpuProcessTransport]).
 */
actual object PlatformGpuProcessTransportFactory {
    actual val isIpcSupported: Boolean = true

    actual fun createTransport(): GpuProcessTransport = KNodeGpuProcessTransport()
}
