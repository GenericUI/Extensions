package com.nexustools.genericui.ext.xr

/**
 * Homogeneous 3D point/vector compatible with W3C `DOMPointReadOnly` (`x`, `y`, `z`, `w`).
 */
data class XrPoint(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0,
    val w: Double = 1.0
)
