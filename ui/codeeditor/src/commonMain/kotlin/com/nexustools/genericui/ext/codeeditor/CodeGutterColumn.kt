package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI gutter [Composite] rendering line numbers, breakpoint toggles, fold toggle
 * buttons (`▾` / `▸`), and diagnostic severity markers synchronized with visible document lines.
 */
class CodeGutterColumn(
    theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
    lineHeightPx: Float = 20f,
    gutterWidthPx: Float = 56f
) : Composite(
    classPrefix = "code-gutter",
    tagName = "genericui:code-gutter"
) {
    private val rowsStack = StyledContainer(
        classPrefix = "code-gutter-rows",
        tagName = "genericui:code-gutter-rows"
    ).apply {
        addClass("d-flex", "flex-column")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.width = CssLength.PERCENT_100
    }

    private var trackedLineNumbers: List<Int> = emptyList()

    var theme: CodeEditorTheme = theme
        set(value) {
            field = value
            style.backgroundColor = value.gutterBackground
            rowsStack.style.backgroundColor = value.gutterBackground
        }

    var lineHeightPx: Float = lineHeightPx
        set(value) {
            field = value.coerceAtLeast(10f)
        }

    var gutterWidthPx: Float = gutterWidthPx
        set(value) {
            field = value.coerceAtLeast(24f)
            style.width = CssLength.px(field)
            style.minWidth = CssLength.px(field)
            style.maxWidth = CssLength.px(field)
        }

    var onToggleBreakpoint: ((docLine: Int) -> Unit)? = null
    var onToggleFold: ((docLine: Int) -> Unit)? = null
    var onLineSelected: ((docLine: Int) -> Unit)? = null
    var onDiagnosticHover: ((docLine: Int, diagnostic: CodeDiagnostic?) -> Unit)? = null

    val renderedRowCount: Int
        get() = rowsStack.children.size

    val renderedLineNumbers: List<Int>
        get() = trackedLineNumbers

    internal val renderedRows: List<AbstractComponent>
        get() = rowsStack.children.toList()

    init {
        addClass("code-gutter")
        style.width = CssLength.px(gutterWidthPx)
        style.minWidth = CssLength.px(gutterWidthPx)
        style.maxWidth = CssLength.px(gutterWidthPx)
        style.height = CssLength.PERCENT_100
        style.backgroundColor = theme.gutterBackground
        rowsStack.style.backgroundColor = theme.gutterBackground
        rowsStack.style.height = CssLength.PERCENT_100
        addCompositeChild(rowsStack)
    }

    fun updateGutter(
        visibleDocLines: List<Int>,
        activeLine: Int,
        breakpoints: Set<Int>,
        foldingRegions: List<CodeFoldingRegion>,
        diagnostics: List<CodeDiagnostic>,
        firstVisibleIndex: Int = 0,
        maxVisibleRows: Int = Int.MAX_VALUE
    ) {
        rowsStack.clearChildren()
        style.backgroundColor = theme.gutterBackground
        rowsStack.style.backgroundColor = theme.gutterBackground

        val safeFirst = firstVisibleIndex.coerceAtLeast(0)
        val slice = if (safeFirst >= visibleDocLines.size) {
            emptyList()
        } else {
            visibleDocLines.subList(safeFirst, visibleDocLines.size).take(maxVisibleRows.coerceAtLeast(0))
        }
        trackedLineNumbers = slice.map { it + 1 }

        val foldByStartLine = foldingRegions.associateBy { it.startLine }

        for (docLine in slice) {
            val isActive = docLine == activeLine
            val hasBreakpoint = docLine in breakpoints
            val fold = foldByStartLine[docLine]
            val lineDiags = diagnostics.filter {
                docLine in it.range.normalizedStart.line..it.range.normalizedEnd.line
            }
            val topDiag = lineDiags.minByOrNull { it.severity.ordinal }

            val row = StyledContainer(
                classPrefix = "code-gutter-row",
                tagName = "genericui:code-gutter-row"
            ).apply {
                addClass("code-gutter-row", "d-flex", "flex-row")
                if (isActive) {
                    addClass("code-gutter-row-active")
                }
                bootstrap.display = DisplayMode.FLEX
                bootstrap.flexDirection = FlexDirection.ROW
                bootstrap.alignItems = AlignItems.CENTER
                style.update {
                    display = CssDisplay.FLEX
                    flexDirection = FlexDirection.ROW
                    alignItems = AlignItems.CENTER
                    gap = CssLength.px(2)
                    width = CssLength.PERCENT_100
                    height = CssLength.px(lineHeightPx)
                    minHeight = CssLength.px(lineHeightPx)
                    backgroundColor = if (isActive) theme.activeLineBackground else theme.gutterBackground
                }
            }

            val bpBtn = StyledButton(
                text = if (hasBreakpoint) "●" else " ",
                type = BootstrapType.NONE,
                size = BootstrapSize.SM,
                styledClassPrefix = "code-gutter-bp"
            ).apply {
                addClass("code-gutter-bp")
                if (hasBreakpoint) {
                    addClass("active")
                }
                tooltipText = if (hasBreakpoint) "Remove breakpoint" else "Toggle breakpoint"
                style.color = if (hasBreakpoint) theme.errorSquiggle else theme.gutterText
                setOnClick {
                    onToggleBreakpoint?.invoke(docLine)
                }
            }
            row.addChild(bpBtn)

            if (topDiag != null) {
                val diagBadge = Text(text = "!").apply {
                    addClass("code-gutter-diag", "code-gutter-diag-${topDiag.severity.name.lowercase()}")
                    tooltipText = "[${topDiag.severity.name}] ${topDiag.message}"
                    style.color = theme.colorForDiagnostic(topDiag.severity)
                    setOnPointerEnter {
                        onDiagnosticHover?.invoke(docLine, topDiag)
                    }
                    setOnPointerLeave {
                        onDiagnosticHover?.invoke(docLine, null)
                    }
                }
                row.addChild(diagBadge)
            }

            val lineNumText = Text(text = (docLine + 1).toString()).apply {
                addClass("code-gutter-line-num")
                if (isActive) {
                    addClass("active")
                }
                style.flexGrow = 1f
                style.color = if (isActive) theme.caretColor else theme.gutterText
                setOnPointerDown {
                    onLineSelected?.invoke(docLine)
                }
            }
            row.addChild(lineNumText)

            if (fold != null) {
                val foldBtn = StyledButton(
                    text = if (fold.isCollapsed) "▸" else "▾",
                    type = BootstrapType.NONE,
                    size = BootstrapSize.SM,
                    styledClassPrefix = "code-gutter-fold-btn"
                ).apply {
                    addClass("code-gutter-fold-btn")
                    tooltipText = if (fold.isCollapsed) "Expand region" else "Collapse region"
                    style.color = theme.gutterText
                    setOnClick {
                        onToggleFold?.invoke(docLine)
                    }
                }
                row.addChild(foldBtn)
            }

            rowsStack.addChild(row)
        }
    }
}
