package com.nexustools.genericui.ext.fontawesome

/**
 * Provider contract for resolving FontAwesome icons through the strict 3-tier native pipeline:
 * 1. Tier 1: Vector SVG or Android Vector Drawable XML.
 * 2. Tier 2: Direct glyph rendering via an embedded multi-font typeface.
 * 3. Tier 3: Lazy in-memory raster `ImageBuffer` generated strictly for icons actually used.
 */
interface FontAwesomeDrawableProvider {
    /**
     * Resolves an icon by [iconName] and [style] using the given backend [capabilities].
     */
    fun resolveDrawable(
        iconName: String,
        style: FontAwesomeIconStyle = FontAwesomeIconStyle.SOLID,
        sizePx: Int = 20,
        colorHex: String = "#000000",
        secondaryOpacity: Float = 0.4f,
        capabilities: FontAwesomeBackendCapabilities = FontAwesomeRenderer.defaultCapabilities
    ): FontAwesomeResolvedDrawable

    /**
     * Clears any cached lazy raster drawables held by this provider.
     */
    fun clearRasterCache()
}
