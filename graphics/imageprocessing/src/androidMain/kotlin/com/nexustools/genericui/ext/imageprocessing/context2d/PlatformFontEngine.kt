package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor

/**
 * Android [PlatformFontEngine] implementation providing deterministic SFNT (`@font-face`) and
 * proportional Unicode metrics & rasterization without requiring Android framework UI stubs.
 */
actual object PlatformFontEngine {

    actual fun registerFontFace(
        family: String,
        fontBytes: ByteArray,
        weight: Int,
        italic: Boolean
    ): Boolean = FallbackPlatformFontEngine.registerFontFace(family, fontBytes, weight, italic)

    actual fun clearRegisteredFontFaces() {
        FallbackPlatformFontEngine.clearRegisteredFontFaces()
    }

    actual fun fontMetrics(
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): FontLineMetrics =
        FallbackPlatformFontEngine.fontMetrics(fontFamily, fontSizePx, fontWeight, fontStyle, fontStretch)

    actual fun measureText(
        text: String,
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch,
        fontVariantCaps: ImageBufferFontVariantCaps,
        letterSpacingPx: Float,
        wordSpacingPx: Float,
        textAlign: ImageBufferTextAlign,
        textBaseline: ImageBufferTextBaseline
    ): ImageBufferTextMetrics = FallbackPlatformFontEngine.measureText(
        text, fontFamily, fontSizePx, fontWeight, fontStyle, fontStretch,
        fontVariantCaps, letterSpacingPx, wordSpacingPx, textAlign, textBaseline
    )

    actual fun renderText(
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float?,
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch,
        fontVariantCaps: ImageBufferFontVariantCaps,
        letterSpacingPx: Float,
        wordSpacingPx: Float,
        textAlign: ImageBufferTextAlign,
        textBaseline: ImageBufferTextBaseline,
        direction: ImageBufferTextDirection,
        transform: ImageBufferMatrix2D,
        strokeMode: Boolean,
        strokeLineWidth: Float,
        antialias: Boolean,
        shadowBlur: Float,
        shadowColor: RgbaColor,
        shadowOffsetX: Float,
        shadowOffsetY: Float,
        surfaceWidth: Int,
        surfaceHeight: Int,
        plotPixel: (px: Int, py: Int, coverage: Float, isShadow: Boolean, localX: Float, localY: Float) -> Unit
    ) {
        FallbackPlatformFontEngine.renderText(
            text, x, y, maxWidth, fontFamily, fontSizePx, fontWeight, fontStyle, fontStretch,
            fontVariantCaps, letterSpacingPx, wordSpacingPx, textAlign, textBaseline, direction,
            transform, strokeMode, strokeLineWidth, antialias, shadowBlur, shadowColor,
            shadowOffsetX, shadowOffsetY, surfaceWidth, surfaceHeight, plotPixel
        )
    }
}
