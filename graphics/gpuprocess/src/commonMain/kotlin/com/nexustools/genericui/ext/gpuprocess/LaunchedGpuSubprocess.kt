package com.nexustools.genericui.ext.gpuprocess

/**
 * Running external desktop GPU subprocess alongside its watchdog client and IPC transport.
 */
internal data class LaunchedGpuSubprocess(
    val handle: GpuSubprocessHandle,
    val clientTransport: GpuProcessTransport,
    val watchdogClient: GpuProcessClient,
    val endpointName: String,
    val runtimeDir: String,
    val capabilities: GpuProcessCapabilities
)
