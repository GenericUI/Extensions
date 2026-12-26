package com.nexustools.genericui.ext.fontawesome

/**
 * Strict 3-tier native rendering tiers for FontAwesome icons (zero `:extensions:ui:alien` dependency).
 */
enum class FontAwesomeRenderTier(val tierLevel: Int) {
    /** Tier 1: Vector SVG markup (`<svg ...>`). */
    VECTOR_SVG(1),

    /** Tier 1: Android XML Vector Drawable (`<vector ...>`). */
    VECTOR_ANDROID_XML(1),

    /** Tier 2: Direct glyph rendering via an embedded multi-font typeface. */
    GLYPH_FONT(2),

    /** Tier 3: Lazy in-memory raster `ImageBuffer` generated strictly for icons actually used. */
    LAZY_RASTER(3)
}
