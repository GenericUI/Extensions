package com.nexustools.genericui.ext.imageprocessing.context2d

/**
 * Resolved vertical typographic line metrics in CSS pixels for a font face and pixel size.
 */
data class FontLineMetrics(
    val ascent: Float,
    val descent: Float,
    val leading: Float = 0f,
    val xHeight: Float = ascent * 0.65f,
    val capHeight: Float = ascent * 0.88f
) {
    val lineHeight: Float
        get() = ascent + descent + leading
}
