package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI [Popover] presenting selectable quick-fix and refactoring actions.
 */
class CodeQuickFixMenu(
    var theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE
) : Popover(
    title = "Quick Fixes",
    placement = Placement.BOTTOM_START
) {
    private val listStack = StyledContainer(
        classPrefix = "code-quickfix-list",
        tagName = "genericui:code-quickfix-list"
    ).apply {
        addClass("code-quickfix-list", "d-flex", "flex-column")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.gap = CssLength.px(2)
        style.padding = CssEdgeLengths.px(4, 4)
        style.minWidth = CssLength.px(200)
    }

    var actions: List<String> = emptyList()
        private set

    var onActionSelected: ((index: Int, label: String) -> Unit)? = null

    init {
        addClass("code-quickfix-menu")
        isVisible = false
        addChild(listStack)
    }

    fun showActions(
        items: List<String>,
        anchor: AbstractComponent? = null,
        x: Int = 0,
        y: Int = 0
    ) {
        if (items.isEmpty()) {
            dismiss()
            return
        }
        actions = items
        listStack.clearChildren()
        listStack.style.backgroundColor = theme.gutterBackground
        items.forEachIndexed { idx, label ->
            val btn = StyledButton(
                text = label,
                type = BootstrapType.NONE,
                size = BootstrapSize.SM,
                styledClassPrefix = "code-quickfix-item"
            ).apply {
                addClass("code-quickfix-item")
                style.width = CssLength.PERCENT_100
                style.color = theme.caretColor
                style.backgroundColor = theme.gutterBackground
                setOnClick {
                    onActionSelected?.invoke(idx, label)
                    dismiss()
                }
            }
            listStack.addChild(btn)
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
        actions = emptyList()
        listStack.clearChildren()
        hide()
    }
}
