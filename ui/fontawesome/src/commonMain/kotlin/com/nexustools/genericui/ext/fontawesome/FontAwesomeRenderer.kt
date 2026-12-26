package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Strict 3-tier native FontAwesome renderer with **zero `:extensions:ui:alien` dependency**.
 *
 * Rendering tier selection order:
 * 1. **Tier 1 (`VECTOR_SVG` / `VECTOR_ANDROID_XML`)** when the backend supports vector drawables.
 * 2. **Tier 2 (`GLYPH_FONT`)** when the backend supports multi-font embedding and the style font is available.
 * 3. **Tier 3 (`LAZY_RASTER`)** lazy in-memory `ImageBuffer` generation strictly on demand for each
 *    icon actually requested — unused icons are **never** rasterized.
 */
class FontAwesomeRenderer(
    private val catalog: FontAwesomeCatalog = FontAwesomeCatalog,
    private val rasterProvider: (FontAwesomeIconEntry, FontAwesomeIconStyle, Int, String, Float) -> ImageBuffer =
        FontAwesomeRasterizer::rasterize
) : FontAwesomeDrawableProvider {

    private val logger: NullLogger = NullLogger("genericui:fontawesome:renderer")
    private val lazyRasterCache: MutableMap<FontAwesomeCacheKey, ImageBuffer> = mutableMapOf()

    /**
     * Total number of raster images generated lazily by this renderer instance.
     */
    var rasterGenerationCount: Int = 0
        private set

    /**
     * Number of lazily cached raster entries currently stored in memory.
     */
    val cachedRasterCount: Int
        get() = lazyRasterCache.size

    /**
     * Returns `true` if a Tier 3 raster buffer has already been generated and cached for [key].
     */
    fun isRasterCached(key: FontAwesomeCacheKey): Boolean =
        lazyRasterCache.containsKey(key)

    /**
     * Selects the highest-priority native [FontAwesomeRenderTier] available for [capabilities]
     * and [style] without generating any drawable bytes.
     */
    fun selectTier(
        style: FontAwesomeIconStyle,
        capabilities: FontAwesomeBackendCapabilities
    ): FontAwesomeRenderTier = when {
        capabilities.supportsSvg -> FontAwesomeRenderTier.VECTOR_SVG
        capabilities.supportsAndroidVectorXml -> FontAwesomeRenderTier.VECTOR_ANDROID_XML
        capabilities.supportsMultiFont && catalog.isFontAvailable(style) -> FontAwesomeRenderTier.GLYPH_FONT
        capabilities.supportsRasterDrawable -> FontAwesomeRenderTier.LAZY_RASTER
        else -> throw GenericUiException(
            "Backend supports no FontAwesome rendering tier for style=${style.name} ($capabilities)"
        )
    }

    override fun resolveDrawable(
        iconName: String,
        style: FontAwesomeIconStyle,
        sizePx: Int,
        colorHex: String,
        secondaryOpacity: Float,
        capabilities: FontAwesomeBackendCapabilities
    ): FontAwesomeResolvedDrawable {
        val entry = catalog.require(iconName, style)
        val safeSize = sizePx.coerceAtLeast(1)
        val tier = selectTier(style, capabilities)

        return when (tier) {
            FontAwesomeRenderTier.VECTOR_SVG -> {
                val svg = FontAwesomeVectorBuilder.toSvg(entry, style, safeSize, colorHex, secondaryOpacity)
                FontAwesomeResolvedDrawable.Svg(entry, style, safeSize, colorHex, svg)
            }
            FontAwesomeRenderTier.VECTOR_ANDROID_XML -> {
                val xml = FontAwesomeVectorBuilder.toAndroidVectorXml(entry, style, safeSize, colorHex, secondaryOpacity)
                FontAwesomeResolvedDrawable.AndroidVectorXml(entry, style, safeSize, colorHex, xml)
            }
            FontAwesomeRenderTier.GLYPH_FONT -> {
                val fontFamily = catalog.proPack?.fontFamilyFor(style) ?: style.fontFamily
                FontAwesomeResolvedDrawable.GlyphFont(
                    entry = entry,
                    style = style,
                    sizePx = safeSize,
                    colorHex = colorHex,
                    fontFamily = fontFamily,
                    fontWeight = style.fontWeight,
                    glyph = entry.glyphText()
                )
            }
            FontAwesomeRenderTier.LAZY_RASTER -> {
                val key = FontAwesomeCacheKey(
                    iconName = entry.name,
                    style = style,
                    sizePx = safeSize,
                    colorHex = colorHex.lowercase(),
                    secondaryOpacity = secondaryOpacity
                )
                val cached = lazyRasterCache[key]
                if (cached != null) {
                    FontAwesomeResolvedDrawable.RasterBuffer(
                        entry = entry,
                        style = style,
                        sizePx = safeSize,
                        colorHex = colorHex,
                        buffer = cached,
                        cacheKey = key,
                        fromCache = true
                    )
                } else {
                    val generated = rasterProvider(entry, style, safeSize, colorHex, secondaryOpacity)
                    lazyRasterCache[key] = generated
                    rasterGenerationCount++
                    logger.debug("Lazily rasterized FontAwesome icon '${entry.name}' (${style.name}, ${safeSize}px, $colorHex)")
                    FontAwesomeResolvedDrawable.RasterBuffer(
                        entry = entry,
                        style = style,
                        sizePx = safeSize,
                        colorHex = colorHex,
                        buffer = generated,
                        cacheKey = key,
                        fromCache = false
                    )
                }
            }
        }
    }

    override fun clearRasterCache() {
        lazyRasterCache.clear()
        rasterGenerationCount = 0
    }

    companion object {
        /**
         * Process-wide default capabilities used when callers do not supply an explicit override.
         */
        var defaultCapabilities: FontAwesomeBackendCapabilities =
            FontAwesomeBackendCapabilities.forTarget(BackendTarget.Web)

        /**
         * Shared default [FontAwesomeRenderer] instance.
         */
        val shared: FontAwesomeRenderer = FontAwesomeRenderer()
    }
}
