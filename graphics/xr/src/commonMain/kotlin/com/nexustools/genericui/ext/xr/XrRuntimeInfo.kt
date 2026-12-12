package com.nexustools.genericui.ext.xr

/**
 * Diagnostic snapshot describing the detected OpenXR / WebXR runtime on the active platform.
 */
data class XrRuntimeInfo(
    val available: Boolean,
    val backendId: String,
    val runtimeName: String? = null,
    val manifestPath: String? = null,
    val libraryPath: String? = null,
    val reason: String? = null
)
