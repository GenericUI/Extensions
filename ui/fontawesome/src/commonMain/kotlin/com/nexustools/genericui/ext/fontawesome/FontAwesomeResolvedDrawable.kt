package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.image.ImageBuffer

/**
 * Result of resolving a FontAwesome icon through the strict 3-tier rendering pipeline.
 */
sealed class FontAwesomeResolvedDrawable {
    abstract val tier: FontAwesomeRenderTier
    abstract val entry: FontAwesomeIconEntry
    abstract val style: FontAwesomeIconStyle
    abstract val sizePx: Int
    abstract val colorHex: String

    /** Tier 1: Inline SVG markup string. */
    data class Svg(
        override val entry: FontAwesomeIconEntry,
        override val style: FontAwesomeIconStyle,
        override val sizePx: Int,
        override val colorHex: String,
        val svgMarkup: String
    ) : FontAwesomeResolvedDrawable() {
        override val tier: FontAwesomeRenderTier = FontAwesomeRenderTier.VECTOR_SVG
    }

    /** Tier 1: Android Vector Drawable XML string. */
    data class AndroidVectorXml(
        override val entry: FontAwesomeIconEntry,
        override val style: FontAwesomeIconStyle,
        override val sizePx: Int,
        override val colorHex: String,
        val vectorXml: String
    ) : FontAwesomeResolvedDrawable() {
        override val tier: FontAwesomeRenderTier = FontAwesomeRenderTier.VECTOR_ANDROID_XML
    }

    /** Tier 2: Direct FontAwesome glyph font rendering descriptor. */
    data class GlyphFont(
        override val entry: FontAwesomeIconEntry,
        override val style: FontAwesomeIconStyle,
        override val sizePx: Int,
        override val colorHex: String,
        val fontFamily: String,
        val fontWeight: Int,
        val glyph: String
    ) : FontAwesomeResolvedDrawable() {
        override val tier: FontAwesomeRenderTier = FontAwesomeRenderTier.GLYPH_FONT
    }

    /** Tier 3: Lazily generated in-memory raster pixel buffer. */
    data class RasterBuffer(
        override val entry: FontAwesomeIconEntry,
        override val style: FontAwesomeIconStyle,
        override val sizePx: Int,
        override val colorHex: String,
        val buffer: ImageBuffer,
        val cacheKey: FontAwesomeCacheKey,
        val fromCache: Boolean
    ) : FontAwesomeResolvedDrawable() {
        override val tier: FontAwesomeRenderTier = FontAwesomeRenderTier.LAZY_RASTER
    }
}
