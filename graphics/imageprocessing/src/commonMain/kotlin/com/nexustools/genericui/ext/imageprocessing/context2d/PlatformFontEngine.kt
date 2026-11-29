package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor

/**
 * Cross-platform font resolution, `@font-face` registration, real glyph measurement, and
 * antialiased rasterization engine used by [ImageBuffer2DContext] implementations and Alien layout.
 */
expect object PlatformFontEngine {

    /**
     * Registers raw `@font-face` font bytes (TTF, OTF, or WOFF1) under [family] with the given
     * CSS [weight] (`100..900`) and [italic] style flag. Returns `true` if parsed/accepted.
     */
    fun registerFontFace(
        family: String,
        fontBytes: ByteArray,
        weight: Int = 400,
        italic: Boolean = false
    ): Boolean

    /**
     * Clears all dynamically registered `@font-face` fonts.
     */
    fun clearRegisteredFontFaces()

    /**
     * Resolves typographic line metrics (`ascent`, `descent`, `leading`, `xHeight`, `capHeight`)
     * for the given CSS font specification.
     */
    fun fontMetrics(
        fontFamily: String = "sans-serif",
        fontSizePx: Float = 16f,
        fontWeight: Int = 400,
        fontStyle: ImageBufferFontStyle = ImageBufferFontStyle.NORMAL,
        fontStretch: ImageBufferFontStretch = ImageBufferFontStretch.NORMAL
    ): FontLineMetrics

    /**
     * Measures [text] using the resolved platform or `@font-face` font.
     */
    fun measureText(
        text: String,
        fontFamily: String = "sans-serif",
        fontSizePx: Float = 16f,
        fontWeight: Int = 400,
        fontStyle: ImageBufferFontStyle = ImageBufferFontStyle.NORMAL,
        fontStretch: ImageBufferFontStretch = ImageBufferFontStretch.NORMAL,
        fontVariantCaps: ImageBufferFontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
        letterSpacingPx: Float = 0f,
        wordSpacingPx: Float = 0f,
        textAlign: ImageBufferTextAlign = ImageBufferTextAlign.START,
        textBaseline: ImageBufferTextBaseline = ImageBufferTextBaseline.ALPHABETIC
    ): ImageBufferTextMetrics

    /**
     * Rasterizes [text] into pixel coverage samples via [plotPixel].
     */
    fun renderText(
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float? = null,
        fontFamily: String = "sans-serif",
        fontSizePx: Float = 16f,
        fontWeight: Int = 400,
        fontStyle: ImageBufferFontStyle = ImageBufferFontStyle.NORMAL,
        fontStretch: ImageBufferFontStretch = ImageBufferFontStretch.NORMAL,
        fontVariantCaps: ImageBufferFontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
        letterSpacingPx: Float = 0f,
        wordSpacingPx: Float = 0f,
        textAlign: ImageBufferTextAlign = ImageBufferTextAlign.START,
        textBaseline: ImageBufferTextBaseline = ImageBufferTextBaseline.ALPHABETIC,
        direction: ImageBufferTextDirection = ImageBufferTextDirection.LTR,
        transform: ImageBufferMatrix2D = ImageBufferMatrix2D.IDENTITY,
        strokeMode: Boolean = false,
        strokeLineWidth: Float = 1f,
        antialias: Boolean = true,
        shadowBlur: Float = 0f,
        shadowColor: RgbaColor = RgbaColor.TRANSPARENT,
        shadowOffsetX: Float = 0f,
        shadowOffsetY: Float = 0f,
        surfaceWidth: Int,
        surfaceHeight: Int,
        plotPixel: (px: Int, py: Int, coverage: Float, isShadow: Boolean, localX: Float, localY: Float) -> Unit
    )
}
