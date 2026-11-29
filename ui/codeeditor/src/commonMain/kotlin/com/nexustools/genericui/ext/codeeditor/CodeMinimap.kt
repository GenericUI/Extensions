package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.roundToInt

/**
 * Pure GenericUI IDE minimap overview [Composite] rendering scaled syntax-colored line-intensity
 * bars, diagnostic edge markers, and a draggable viewport indicator using native containers and
 * styled bars with zero Canvas2D dependencies.
 */
class CodeMinimap(
    document: CodeDocumentBuffer = CodeDocumentBuffer(),
    tokenizer: SyntaxTokenizer = SyntaxTokenizer(),
    theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
    width: Int = 96,
    height: Int = 600
) : Composite(
    classPrefix = "code-minimap",
    tagName = "genericui:code-minimap"
) {
    private val layerHost = LayeredContainer(
        tagName = "genericui:code-minimap-layers",
        classPrefix = "code-minimap-layers"
    ).apply {
        style.width = CssLength.PERCENT_100
        style.height = CssLength.PERCENT_100
        style.overflow = OverflowBehavior.HIDDEN
    }

    private val linesStack = VStack(gapPx = 1).apply {
        addClass("code-minimap-lines")
        style.width = CssLength.PERCENT_100
        style.padding = CssEdgeLengths.px(2, 4)
    }

    private val viewportIndicator = StyledContainer(
        classPrefix = "code-minimap-viewport",
        tagName = "genericui:code-minimap-viewport"
    ).apply {
        addClass("code-minimap-viewport")
        style.width = CssLength.PERCENT_100
        style.borderWidth = CssEdgeLengths.px(1)
        style.borderStyle = CssBorderStyle.SOLID
    }

    private val viewportConstraint = LayerConstraint.float(
        alignment = LayerAlignment.TOP_START,
        offsetXPx = 0,
        offsetYPx = 0,
        zIndex = 10,
        passThroughPointerEvents = true
    )

    private var minimapWidthPx: Int = width.coerceAtLeast(48)
    private var minimapHeightPx: Int = height.coerceAtLeast(80)

    var document: CodeDocumentBuffer = document
        set(value) {
            field = value
            refreshMinimap()
        }

    var tokenizer: SyntaxTokenizer = tokenizer
        set(value) {
            field = value
            refreshMinimap()
        }

    var theme: CodeEditorTheme = theme
        set(value) {
            field = value
            refreshMinimap()
        }

    var firstVisibleLine: Int = 0
        set(value) {
            field = value.coerceAtLeast(0)
            updateViewportIndicator()
        }

    var visibleLineCount: Int = 35
        set(value) {
            field = value.coerceAtLeast(1)
            updateViewportIndicator()
        }

    var diagnostics: List<CodeDiagnostic> = emptyList()
        set(value) {
            field = value
            refreshMinimap()
        }

    var onScrollToLineRequested: ((Int) -> Unit)? = null

    val renderedLineCount: Int
        get() = linesStack.children.size

    init {
        addClass("code-minimap")
        style.width = CssLength.px(minimapWidthPx)
        style.minWidth = CssLength.px(minimapWidthPx)
        style.height = CssLength.px(minimapHeightPx)
        style.overflow = OverflowBehavior.HIDDEN

        layerHost.addFillLayer(linesStack, zIndex = 1, passThroughPointerEvents = false)
        layerHost.addLayer(viewportIndicator, viewportConstraint)
        addCompositeChild(layerHost)

        setOnPointerDown { event ->
            handlePointerJump(event.y)
        }
        setOnPointerMove { event ->
            if (event.buttonsMask != 0) {
                handlePointerJump(event.y)
            }
        }

        refreshMinimap()
    }

    fun requestRender() {
        refreshMinimap()
    }

    fun refreshMinimap() {
        linesStack.clearChildren()
        layerHost.style.backgroundColor = theme.gutterBackground

        val lines = document.getLines()
        val tokenized = tokenizer.tokenizeDocument(lines)
        val rowPitchPx = ROW_HEIGHT_PX + ROW_GAP_PX
        val maxRows = (minimapHeightPx / rowPitchPx).coerceAtLeast(1).coerceAtMost(tokenized.size)
        val availableBarWidth = (minimapWidthPx - 14).coerceAtLeast(24).toFloat()

        val diagsByLine = HashMap<Int, CodeDiagnostic>()
        for (diag in diagnostics) {
            val lineIdx = diag.range.normalizedStart.line
            val existing = diagsByLine[lineIdx]
            if (existing == null || diag.severity.ordinal < existing.severity.ordinal) {
                diagsByLine[lineIdx] = diag
            }
        }

        for (lineIdx in 0 until maxRows) {
            val row = HStack(gapPx = 0).apply {
                addClass("code-minimap-line")
                bootstrap.alignItems = AlignItems.CENTER
                style.width = CssLength.PERCENT_100
                style.height = CssLength.px(ROW_HEIGHT_PX)
                style.minHeight = CssLength.px(ROW_HEIGHT_PX)
            }

            val tokens = tokenized[lineIdx]
            var usedWidth = 0f
            for (token in tokens) {
                val segWidth = (token.length * CHAR_SCALE_PX).coerceAtMost(availableBarWidth - usedWidth)
                if (segWidth <= 0f) break
                if (token.type == SyntaxTokenType.WHITESPACE) {
                    val indentSpacer = StyledComponent(classPrefix = "code-minimap-ws").apply {
                        style.width = CssLength.px(segWidth.coerceAtLeast(1f))
                        style.height = CssLength.px(1)
                    }
                    row.addChild(indentSpacer)
                } else {
                    val bar = StyledComponent(classPrefix = "code-minimap-token").apply {
                        addClass("code-minimap-token")
                        style.width = CssLength.px(segWidth.coerceAtLeast(2f))
                        style.height = CssLength.px(ROW_HEIGHT_PX)
                        style.backgroundColor = theme.colorForToken(token.type)
                    }
                    row.addChild(bar)
                }
                usedWidth += segWidth
            }

            val lineDiag = diagsByLine[lineIdx]
            if (lineDiag != null) {
                val diagTick = StyledComponent(classPrefix = "code-minimap-diag").apply {
                    addClass("code-minimap-diag")
                    style.width = CssLength.px(5)
                    style.height = CssLength.px(ROW_HEIGHT_PX)
                    style.backgroundColor = theme.colorForDiagnostic(lineDiag.severity)
                }
                row.addChild(diagTick)
            }

            linesStack.addChild(row)
        }

        updateViewportIndicator()
    }

    private fun updateViewportIndicator() {
        val rowPitchPx = (ROW_HEIGHT_PX + ROW_GAP_PX).toFloat()
        val sliderTop = (firstVisibleLine * rowPitchPx).coerceIn(0f, minimapHeightPx.toFloat())
        val sliderHeight = (visibleLineCount * rowPitchPx)
            .coerceIn(16f, (minimapHeightPx - sliderTop).coerceAtLeast(16f))

        viewportIndicator.style.backgroundColor = theme.minimapViewportOverlay
        viewportIndicator.style.borderColor = theme.gutterText
        viewportIndicator.style.height = CssLength.px(sliderHeight)
        layerHost.setLayerConstraint(
            viewportIndicator,
            viewportConstraint.copy(offsetYPx = sliderTop.roundToInt())
        )
    }

    private fun handlePointerJump(pointerY: Float) {
        val rowPitchPx = (ROW_HEIGHT_PX + ROW_GAP_PX).toFloat()
        val clickedLine = (pointerY / rowPitchPx).toInt()
            .coerceIn(0, (document.lineCount - 1).coerceAtLeast(0))
        val targetFirst = (clickedLine - visibleLineCount / 2).coerceAtLeast(0)
        firstVisibleLine = targetFirst
        onScrollToLineRequested?.invoke(targetFirst)
    }

    companion object {
        private const val ROW_HEIGHT_PX = 2
        private const val ROW_GAP_PX = 1
        private const val CHAR_SCALE_PX = 1.2f
    }
}
