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
 * Pure GenericUI [Popover] displaying hover documentation and symbol info returned by a
 * [CodeHoverProvider].
 */
class CodeHoverPopover(
    var theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE
) : Popover(
    title = "Hover",
    placement = Placement.TOP_START
) {
    private val contentStack = StyledContainer(
        classPrefix = "code-hover-popover-content",
        tagName = "genericui:code-hover-popover-content"
    ).apply {
        addClass("code-hover-popover-content", "d-flex", "flex-column")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.gap = CssLength.px(4)
        style.padding = CssEdgeLengths.px(6, 8)
    }

    val documentationText: Text = Text("", paragraph = true).apply {
        addClass("code-hover-documentation")
    }

    var currentContent: String? = null
        private set

    init {
        addClass("code-hover-popover")
        isVisible = false
        style.maxWidth = CssLength.px(420)
        contentStack.addChild(documentationText)
        addChild(contentStack)
    }

    fun showHover(
        content: String,
        anchor: AbstractComponent? = null,
        x: Int = 0,
        y: Int = 0
    ) {
        if (content.isBlank()) {
            dismiss()
            return
        }
        currentContent = content
        documentationText.text = content
        documentationText.style.color = theme.caretColor
        contentStack.style.backgroundColor = theme.gutterBackground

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
        currentContent = null
        hide()
    }
}
