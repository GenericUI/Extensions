package com.nexustools.genericui.ext.xr

/**
 * Render pipeline parameters (`XRRenderState`).
 */
data class XrRenderState(
    val depthNear: Double = 0.1,
    val depthFar: Double = 1000.0,
    val inlineVerticalFieldOfView: Double? = null,
    val baseLayerWidth: Int = 1024,
    val baseLayerHeight: Int = 1024
)
