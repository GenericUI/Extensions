package com.nexustools.genericui.ext.xr

/**
 * Feature requirements passed to [XrSessionManager.requestSession] (`XRSessionInit`).
 */
data class XrSessionOptions(
    val requiredFeatures: List<String> = emptyList(),
    val optionalFeatures: List<String> = emptyList()
)
