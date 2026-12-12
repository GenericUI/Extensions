package com.nexustools.genericui.ext.xr

/**
 * Viewport rectangle inside an `XRWebGLLayer` framebuffer for a given [XrView].
 */
data class XrViewport(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)
