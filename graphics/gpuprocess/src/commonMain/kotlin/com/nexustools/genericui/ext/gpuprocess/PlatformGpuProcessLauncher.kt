package com.nexustools.genericui.ext.gpuprocess

/**
 * Target-specific launcher for isolated desktop `-gpu` worker processes.
 */
internal expect object PlatformGpuProcessLauncher {
    fun shouldLaunchSubprocess(config: GpuProcessConfig, transport: GpuProcessTransport): Boolean

    fun launchSubprocess(
        config: GpuProcessConfig,
        endpointName: String,
        authToken: String,
        epochId: Long,
        backendKind: GpuProcessBackendKind,
        forceSoftwareCompute: Boolean,
        useInMemorySurfaces: Boolean
    ): LaunchedGpuSubprocess
}
