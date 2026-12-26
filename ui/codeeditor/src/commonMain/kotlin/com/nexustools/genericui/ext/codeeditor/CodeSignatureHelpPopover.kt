package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI [Popover] displaying active call signatures returned by a
 * [CodeSignatureHelpProvider].
 */
class CodeSignatureHelpPopover(
    var theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE
) : Popover(
    title = "Signature Help",
    placement = Placement.TOP_START
) {
    private val listStack = StyledContainer(
        classPrefix = "code-signature-help-content",
        tagName = "genericui:code-signature-help-content"
    ).apply {
        addClass("code-signature-help-content", "d-flex", "flex-column")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.gap = CssLength.px(2)
        style.padding = CssEdgeLengths.px(6, 8)
    }

    var signatures: List<String> = emptyList()
        private set

    init {
        addClass("code-signature-help-popover")
        isVisible = false
        style.maxWidth = CssLength.px(480)
        addChild(listStack)
    }

    fun showSignatures(
        items: List<String>,
        anchor: AbstractComponent? = null,
        x: Int = 0,
        y: Int = 0
    ) {
        if (items.isEmpty()) {
            dismiss()
            return
        }
        signatures = items
        listStack.clearChildren()
        listStack.style.backgroundColor = theme.gutterBackground
        for (sig in items) {
            listStack.addChild(
                Text(text = sig).apply {
                    addClass("code-signature-help-item")
                    style.color = theme.caretColor
                }
            )
        }

        val hasNativeFactory = (anchor?.resolveActiveFactory() ?: resolveActiveFactory() ?: GenericUI.activeFactory) != null
        if (hasNativeFactory) {
            showAnchored(anchor, x, y)
        } else {
            if (parent == null && anchor != null) {
                parent = anchor
            }
            isVisible = true
        }
    }

    fun dismiss() {
        signatures = emptyList()
        listStack.clearChildren()
        hide()
    }
}
