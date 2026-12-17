package com.nexustools.genericui.ext.gpuprocess

/**
 * Mobile (`androidMain` / `iosMain`) transport factory using [InMemoryGpuProcessTransport] since
 * mobile targets do not spawn isolated desktop GPU subprocesses.
 */
actual object PlatformGpuProcessTransportFactory {
    actual val isIpcSupported: Boolean = false

    actual fun createTransport(): GpuProcessTransport = InMemoryGpuProcessTransport()
}
