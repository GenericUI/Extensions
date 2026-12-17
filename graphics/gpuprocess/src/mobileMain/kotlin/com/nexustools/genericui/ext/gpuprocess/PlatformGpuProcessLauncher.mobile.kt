package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Mobile (`androidMain` / `iosMain`) implementation of [PlatformGpuProcessLauncher].
 */
internal actual object PlatformGpuProcessLauncher {
    actual fun shouldLaunchSubprocess(config: GpuProcessConfig, transport: GpuProcessTransport): Boolean = false

    actual fun launchSubprocess(
        config: GpuProcessConfig,
        endpointName: String,
        authToken: String,
        epochId: Long,
        backendKind: GpuProcessBackendKind,
        forceSoftwareCompute: Boolean,
        useInMemorySurfaces: Boolean
    ): LaunchedGpuSubprocess {
        throw UnsupportedBackendCapabilityException(
            "gpuSubprocess",
            "Mobile",
            "External GPU subprocesses are only supported on desktop targets."
        )
    }
}
