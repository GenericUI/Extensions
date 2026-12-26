package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.style.css.CssLength

/**
 * Interactive button widget combining a 3-tier [FontAwesomeIcon] with an optional caption label
 * inside a [Composite], avoiding custom native implementations across all GenericUI backends.
 */
open class FontAwesomeButton(
    iconName: String,
    text: String = "",
    iconStyle: FontAwesomeIconStyle = FontAwesomeIconStyle.SOLID,
    iconSizePx: Int = 18,
    iconColorHex: String = "#000000",
    type: BootstrapType = BootstrapType.SECONDARY,
    size: BootstrapSize = BootstrapSize.MD,
    outline: Boolean = false,
    tooltipText: String? = null,
    drawableProvider: FontAwesomeDrawableProvider = FontAwesomeRenderer.shared,
    capabilities: FontAwesomeBackendCapabilities = FontAwesomeRenderer.defaultCapabilities
) : Composite(classPrefix = "fa-btn", tagName = "button") {

    private val nativeButton: Button = Button(
        text = "",
        icon = null,
        type = type,
        size = size,
        outline = outline
    )

    val iconComponent: FontAwesomeIcon = FontAwesomeIcon(
        iconName = iconName,
        iconStyle = iconStyle,
        sizePx = iconSizePx,
        colorHex = iconColorHex,
        drawableProvider = drawableProvider,
        capabilities = capabilities
    )

    private val labelComponent: Text = Text(text = text)

    override val focusDelegateChild: AbstractComponent
        get() = nativeButton

    var text: String = text
        set(value) {
            field = value
            labelComponent.text = value
            rebuildChildren()
        }

    var iconName: String
        get() = iconComponent.iconName
        set(value) {
            iconComponent.iconName = value
            rebuildChildren()
        }

    var iconStyle: FontAwesomeIconStyle
        get() = iconComponent.iconStyle
        set(value) {
            iconComponent.iconStyle = value
            rebuildChildren()
        }

    var iconSizePx: Int
        get() = iconComponent.sizePx
        set(value) {
            iconComponent.sizePx = value
            rebuildChildren()
        }

    var iconColorHex: String
        get() = iconComponent.colorHex
        set(value) {
            iconComponent.colorHex = value
            rebuildChildren()
        }

    val activeTier: FontAwesomeRenderTier?
        get() = iconComponent.activeTier

    override var onClick: (() -> Unit)?
        get() = nativeButton.onClick
        set(value) {
            nativeButton.onClick = value
        }

    init {
        style.display = CssDisplay.INLINE_FLEX
        style.alignItems = AlignItems.CENTER
        style.justifyContent = JustifyContent.CENTER
        style.gap = CssLength.px(6)
        this.tooltipText = tooltipText
        nativeButton.tooltipText = tooltipText
        rebuildChildren()
    }

    private fun rebuildChildren() {
        clearCompositeChildren()
        nativeButton.tintImageToTheme = false
        when (val resolved = iconComponent.resolvedDrawable) {
            is FontAwesomeResolvedDrawable.Svg -> {
                nativeButton.icon = resolved.svgMarkup
                nativeButton.text = text
                addCompositeChild(nativeButton)
            }
            is FontAwesomeResolvedDrawable.AndroidVectorXml -> {
                nativeButton.icon = resolved.vectorXml
                nativeButton.text = text
                addCompositeChild(nativeButton)
            }
            is FontAwesomeResolvedDrawable.GlyphFont -> {
                nativeButton.icon = null
                nativeButton.text = if (text.isEmpty()) resolved.glyph else "${resolved.glyph} $text"
                addCompositeChild(nativeButton)
            }
            is FontAwesomeResolvedDrawable.RasterBuffer, null -> {
                nativeButton.icon = null
                nativeButton.text = text
                addCompositeChild(iconComponent)
                if (text.isNotEmpty()) {
                    addCompositeChild(labelComponent)
                }
            }
        }
    }
}
