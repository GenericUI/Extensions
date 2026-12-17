package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI [Popover] displaying filterable IntelliSense [CompletionItem] rows with kind
 * badges, optional detail labels, keyboard selection highlighting, and click-to-accept callbacks.
 */
class CodeCompletionPopover(
    var theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
    private val maxVisibleItems: Int = 8
) : Popover(
    title = "Completions",
    placement = Placement.BOTTOM_START
) {
    private val listStack = StyledContainer(
        classPrefix = "code-completion-list",
        tagName = "genericui:code-completion-list"
    ).apply {
        addClass("code-completion-list", "d-flex", "flex-column")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.gap = CssLength.px(2)
        style.padding = CssEdgeLengths.px(4, 4)
        style.minWidth = CssLength.px(220)
    }

    private val rowButtons = mutableListOf<StyledButton>()

    var items: List<CompletionItem> = emptyList()
        private set

    var selectedIndex: Int = 0
        private set

    var onItemSelected: ((index: Int, item: CompletionItem) -> Unit)? = null

    val renderedRowCount: Int
        get() = rowButtons.size

    init {
        addClass("code-completion-popover")
        isVisible = false
        addChild(listStack)
    }

    fun showCompletions(
        completions: List<CompletionItem>,
        selected: Int = 0,
        anchor: AbstractComponent? = null,
        x: Int = 0,
        y: Int = 0
    ) {
        if (completions.isEmpty()) {
            dismiss()
            return
        }
        items = completions
        selectedIndex = selected.coerceIn(0, completions.lastIndex)
        rebuildRows()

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

    fun updateSelection(index: Int) {
        if (items.isEmpty()) return
        selectedIndex = index.coerceIn(0, items.lastIndex)
        rowButtons.forEachIndexed { idx, btn ->
            if (idx == selectedIndex) {
                btn.addClass("active")
                btn.style.backgroundColor = theme.selectionBackground
            } else {
                btn.removeClass("active")
                btn.style.backgroundColor = theme.gutterBackground
            }
        }
    }

    fun filterByPrefix(
        sourceItems: List<CompletionItem>,
        prefix: String,
        anchor: AbstractComponent? = null,
        x: Int = 0,
        y: Int = 0
    ): List<CompletionItem> {
        val filtered = if (prefix.isEmpty()) {
            sourceItems
        } else {
            sourceItems.filter { it.label.startsWith(prefix, ignoreCase = true) }
        }
        showCompletions(filtered, selected = 0, anchor = anchor, x = x, y = y)
        return filtered
    }

    fun dismiss() {
        items = emptyList()
        selectedIndex = 0
        rowButtons.clear()
        listStack.clearChildren()
        hide()
    }

    private fun rebuildRows() {
        listStack.clearChildren()
        listStack.style.backgroundColor = theme.gutterBackground
        rowButtons.clear()

        val capped = items.take(maxVisibleItems.coerceAtLeast(1))
        capped.forEachIndexed { idx, item ->
            val isSelected = idx == selectedIndex
            val detailSuffix = item.detail?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            val rowBtn = StyledButton(
                text = "[${item.kind.badgeChar}] ${item.label}$detailSuffix",
                type = BootstrapType.NONE,
                size = BootstrapSize.SM,
                styledClassPrefix = "code-completion-item"
            ).apply {
                addClass("code-completion-item")
                if (isSelected) {
                    addClass("active")
                }
                style.width = CssLength.PERCENT_100
                style.color = theme.caretColor
                style.backgroundColor = if (isSelected) theme.selectionBackground else theme.gutterBackground
                setOnClick {
                    selectedIndex = idx
                    onItemSelected?.invoke(idx, item)
                }
            }
            rowButtons.add(rowBtn)

            val rowHolder = HStack(gapPx = 4).apply {
                bootstrap.alignItems = AlignItems.CENTER
                style.width = CssLength.PERCENT_100
            }
            val kindBadge = Badge(
                text = item.kind.badgeChar,
                type = BootstrapType.INFO,
                pill = true
            ).apply {
                addClass("code-completion-kind-badge")
            }
            rowHolder.addChild(kindBadge)
            rowHolder.addChild(rowBtn, weight = 1f)
            if (!item.documentation.isNullOrBlank()) {
                rowHolder.addChild(
                    Text(text = item.documentation).apply {
                        addClass("code-completion-doc")
                        style.color = theme.gutterText
                    }
                )
            }
            listStack.addChild(rowHolder)
        }
    }
}
