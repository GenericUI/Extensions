package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssLength

/**
 * Cross-platform FontAwesome icon widget backed by strict 3-tier native rendering (zero
 * `:extensions:ui:alien` dependency):
 * 1. Tier 1: Inline SVG / Android Vector Drawable XML displayed via an internal [ImageView].
 * 2. Tier 2: Direct Unicode glyph displayed via an internal [Text] styled with the icon font.
 * 3. Tier 3: Lazily rasterized in-memory `ImageBuffer` displayed via an internal [ImageView].
 */
open class FontAwesomeIcon(
    iconName: String,
    iconStyle: FontAwesomeIconStyle = FontAwesomeIconStyle.SOLID,
    sizePx: Int = 20,
    colorHex: String = "#000000",
    secondaryOpacity: Float = 0.4f,
    private val drawableProvider: FontAwesomeDrawableProvider = FontAwesomeRenderer.shared,
    private val capabilities: FontAwesomeBackendCapabilities = FontAwesomeRenderer.defaultCapabilities
) : Composite(classPrefix = "fa-icon", tagName = "span") {

    private val imageChild: ImageView = ImageView(placeholderUrl = null)
    private val glyphChild: Text = Text()

    var iconName: String = iconName
        set(value) {
            field = value
            refresh()
        }

    var iconStyle: FontAwesomeIconStyle = iconStyle
        set(value) {
            field = value
            refresh()
        }

    var sizePx: Int = sizePx.coerceAtLeast(1)
        set(value) {
            field = value.coerceAtLeast(1)
            refresh()
        }

    var colorHex: String = colorHex
        set(value) {
            field = value
            refresh()
        }

    var secondaryOpacity: Float = secondaryOpacity.coerceIn(0f, 1f)
        set(value) {
            field = value.coerceIn(0f, 1f)
            refresh()
        }

    /**
     * Most recently resolved drawable descriptor and selected rendering tier.
     */
    var resolvedDrawable: FontAwesomeResolvedDrawable? = null
        private set

    /**
     * Active rendering tier chosen by [drawableProvider].
     */
    val activeTier: FontAwesomeRenderTier?
        get() = resolvedDrawable?.tier

    init {
        style.display = CssDisplay.INLINE_FLEX
        style.alignItems = AlignItems.CENTER
        style.justifyContent = JustifyContent.CENTER
        refresh()
    }

    /**
     * Re-resolves the icon through the 3-tier rendering pipeline and updates the sealed internal child.
     */
    fun refresh() {
        val sizeLen = CssLength.px(sizePx)
        style.width = sizeLen
        style.height = sizeLen

        val resolved = drawableProvider.resolveDrawable(
            iconName = iconName,
            style = iconStyle,
            sizePx = sizePx,
            colorHex = colorHex,
            secondaryOpacity = secondaryOpacity,
            capabilities = capabilities
        )
        resolvedDrawable = resolved

        clearCompositeChildren()
        when (resolved) {
            is FontAwesomeResolvedDrawable.Svg -> {
                imageChild.style.width = sizeLen
                imageChild.style.height = sizeLen
                imageChild.fallbackText = resolved.entry.name
                imageChild.sourceUrl = resolved.svgMarkup
                addCompositeChild(imageChild)
            }
            is FontAwesomeResolvedDrawable.AndroidVectorXml -> {
                imageChild.style.width = sizeLen
                imageChild.style.height = sizeLen
                imageChild.fallbackText = resolved.entry.name
                imageChild.sourceUrl = resolved.vectorXml
                addCompositeChild(imageChild)
            }
            is FontAwesomeResolvedDrawable.GlyphFont -> {
                glyphChild.text = resolved.glyph
                glyphChild.style.fontFamily = CssFontFamily(familyName = resolved.fontFamily)
                glyphChild.style.fontWeightNumeric = resolved.fontWeight
                glyphChild.style.fontSize = sizeLen
                RgbaColor.fromCss(resolved.colorHex)?.let { parsed ->
                    glyphChild.style.color = parsed
                }
                addCompositeChild(glyphChild)
            }
            is FontAwesomeResolvedDrawable.RasterBuffer -> {
                imageChild.style.width = sizeLen
                imageChild.style.height = sizeLen
                imageChild.fallbackText = resolved.entry.name
                imageChild.setImageBuffer(resolved.buffer)
                addCompositeChild(imageChild)
            }
        }
    }
}
