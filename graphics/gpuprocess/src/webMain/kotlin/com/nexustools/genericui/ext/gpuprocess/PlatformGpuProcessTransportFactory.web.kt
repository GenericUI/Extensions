package com.nexustools.genericui.ext.gpuprocess

/**
 * `webMain` transport factory using [InMemoryGpuProcessTransport] since Web targets do not
 * spawn native IPC child processes.
 */
actual object PlatformGpuProcessTransportFactory {
    actual val isIpcSupported: Boolean = false

    actual fun createTransport(): GpuProcessTransport = InMemoryGpuProcessTransport()
}
