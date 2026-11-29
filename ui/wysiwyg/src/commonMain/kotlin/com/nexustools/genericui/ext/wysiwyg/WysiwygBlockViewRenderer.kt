package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.layout.Divider
import com.nexustools.genericui.component.layout.FlexBox
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI renderer mapping [WysiwygBlock] nodes and [WysiwygMergedSegment]s into native
 * GenericUI containers and typography primitives (`StyledContainer`, `HStack`, `FlexBox`, `Text`,
 * `StyledComponent`, `CheckBox`, `Divider`, `Table`) with zero Canvas2D or Alien dependencies.
 */
class WysiwygBlockViewRenderer {

    private val recycledLineContainers = ArrayDeque<StyledContainer>()

    fun recycleLineContainer(container: StyledContainer) {
        if (recycledLineContainers.size < 64) {
            recycledLineContainers.addLast(container)
        }
    }

    /**
     * Renders [segments] into an existing [HStack] (used for single-line [WysiwygField] display).
     */
    fun populateInlineRow(
        targetRow: AbstractContainer,
        segments: List<WysiwygMergedSegment>,
        placeholder: String = "",
        defaultFontFamily: String? = null,
        defaultFontSizePx: Float? = null,
        onSegmentPointerDown: ((offset: Int) -> Unit)? = null
    ) {
        targetRow.clearChildren()
        if (segments.isEmpty()) {
            if (placeholder.isNotEmpty()) {
                val ph = Text(text = placeholder).apply {
                    addClass("wysiwyg-run", "wysiwyg-placeholder")
                    if (defaultFontFamily != null) {
                        style.fontFamily = CssFontFamily.parse(defaultFontFamily)
                    }
                    if (defaultFontSizePx != null) {
                        style.fontSize = CssLength.px(defaultFontSizePx)
                    }
                }
                targetRow.addChild(ph)
            }
            return
        }
        for (segment in segments) {
            val child = createComponentForSegment(
                segment = segment,
                defaultFontFamily = defaultFontFamily,
                defaultFontSizePx = defaultFontSizePx,
                onSegmentPointerDown = onSegmentPointerDown
            )
            targetRow.addChild(child)
        }
    }

    /**
     * Renders a full [WysiwygBlock] (with merged decorations, selection, and optional caret) into
     * a GenericUI [StyledContainer] block root.
     */
    fun renderBlock(
        blockIndex: Int,
        block: WysiwygBlock,
        decorator: WysiwygTextDecorator? = null,
        selection: WysiwygSelection? = null,
        showCaret: Boolean = false,
        wrapLines: Boolean = true,
        defaultFontFamily: String? = null,
        defaultFontSizePx: Float? = null,
        lineHeightPx: Float? = null,
        onTaskCheckedChanged: ((itemIndex: Int, checked: Boolean) -> Unit)? = null,
        onBlockPointerDown: ((blockIndex: Int, approxOffset: Int) -> Unit)? = null
    ): StyledContainer {
        val root = obtainContainer(blockIndex)
        root.style.textAlign = block.alignment
        if (lineHeightPx != null) {
            root.style.minHeight = CssLength.px(lineHeightPx)
        }

        val blockSelRange = selectionRangeForBlock(blockIndex, block.textLength, selection)
        val blockCaretOffset = if (showCaret && selection != null && selection.isCollapsed && selection.focus.blockIndex == blockIndex) {
            selection.focus.offset.coerceIn(0, block.textLength)
        } else {
            null
        }

        when (block) {
            is WysiwygParagraphBlock -> {
                val segments = mergeBlockRuns(blockIndex, block.runs, block.toPlainText(), decorator, blockSelRange, blockCaretOffset)
                val lineBox = createLineContainer(wrapLines)
                populateInlineRow(lineBox, segments, "", defaultFontFamily, defaultFontSizePx) { off ->
                    onBlockPointerDown?.invoke(blockIndex, off)
                }
                root.addChild(lineBox)
            }
            is WysiwygHeadingBlock -> {
                root.addClass("wysiwyg-heading-${block.clampedLevel}")
                val headingFontSize = when (block.clampedLevel) {
                    1 -> 28f
                    2 -> 24f
                    3 -> 20f
                    4 -> 17f
                    5 -> 15f
                    else -> 13f
                }
                val segments = mergeBlockRuns(blockIndex, block.runs, block.toPlainText(), decorator, blockSelRange, blockCaretOffset)
                val lineBox = createLineContainer(wrapLines)
                populateInlineRow(lineBox, segments, "", defaultFontFamily, headingFontSize) { off ->
                    onBlockPointerDown?.invoke(blockIndex, off)
                }
                root.addChild(lineBox)
            }
            is WysiwygCodeBlock -> {
                root.addClass("wysiwyg-code-block")
                val runs = if (block.text.isEmpty()) emptyList() else listOf(WysiwygTextRun(block.text))
                val decs = buildList {
                    addAll(block.lineDecorations)
                    decorator?.decorate(blockIndex, block.text)?.let { addAll(it) }
                }
                val segments = WysiwygSpanMerger.merge(runs, decs, blockSelRange, blockCaretOffset)
                val lineBox = createLineContainer(wrapLines = false)
                populateInlineRow(lineBox, segments, "", defaultFontFamily ?: "monospace", defaultFontSizePx) { off ->
                    onBlockPointerDown?.invoke(blockIndex, off)
                }
                root.addChild(lineBox)
            }
            is WysiwygBlockquoteBlock -> {
                root.addClass("wysiwyg-blockquote")
                val stack = VStack(gapPx = 4)
                if (block.children.isEmpty()) {
                    val emptyLine = createLineContainer(wrapLines)
                    if (blockCaretOffset != null) {
                        emptyLine.addChild(createCaretComponent())
                    }
                    stack.addChild(emptyLine)
                } else {
                    block.children.forEach { childBlock ->
                        val childView = renderBlock(
                            blockIndex = blockIndex,
                            block = childBlock,
                            decorator = decorator,
                            selection = selection,
                            showCaret = showCaret,
                            wrapLines = wrapLines,
                            defaultFontFamily = defaultFontFamily,
                            defaultFontSizePx = defaultFontSizePx,
                            lineHeightPx = lineHeightPx,
                            onTaskCheckedChanged = onTaskCheckedChanged,
                            onBlockPointerDown = onBlockPointerDown
                        )
                        stack.addChild(childView)
                    }
                }
                root.addChild(stack)
            }
            is WysiwygListBlock -> {
                val listStack = VStack(gapPx = 4)
                var runningOffset = 0
                block.items.forEachIndexed { itemIdx, item ->
                    val itemText = item.toPlainText()
                    val itemLen = item.runs.sumOf { it.plainTextLength }
                    val itemSel = blockSelRange?.let { sel ->
                        val s = (sel.first - runningOffset).coerceIn(0, itemLen)
                        val e = (sel.last + 1 - runningOffset).coerceIn(0, itemLen)
                        if (s < e) s until e else null
                    }
                    val itemCaret = if (blockCaretOffset != null && blockCaretOffset in runningOffset..(runningOffset + itemLen)) {
                        blockCaretOffset - runningOffset
                    } else {
                        null
                    }
                    val decs = decorator?.decorate(blockIndex, itemText).orEmpty()
                    val segments = WysiwygSpanMerger.merge(item.runs, decs, itemSel, itemCaret)

                    val row = HStack(gapPx = 6).apply {
                        addClass("wysiwyg-list-item")
                        bootstrap.alignItems = AlignItems.CENTER
                    }
                    when (block.kind) {
                        WysiwygListKind.BULLET -> row.addChild(Text("•").apply { addClass("wysiwyg-run") })
                        WysiwygListKind.ORDERED -> row.addChild(Text("${block.startNumber + itemIdx}.").apply { addClass("wysiwyg-run") })
                        WysiwygListKind.TASK -> {
                            val cb = CheckBox(label = "", checked = item.checked == true).apply {
                                onCheckedChanged = { next -> onTaskCheckedChanged?.invoke(itemIdx, next) }
                            }
                            row.addChild(cb)
                        }
                    }
                    val contentBox = createLineContainer(wrapLines)
                    populateInlineRow(contentBox, segments, "", defaultFontFamily, defaultFontSizePx) { off ->
                        onBlockPointerDown?.invoke(blockIndex, runningOffset + off)
                    }
                    row.addChild(contentBox, weight = 1f)
                    listStack.addChild(row)
                    runningOffset += itemLen + 1
                }
                root.addChild(listStack)
            }
            is WysiwygTableBlock -> {
                root.addClass("wysiwyg-table")
                val table = Table()
                if (block.headers.isNotEmpty()) {
                    table.setColumns(
                        block.headers.mapIndexed { idx, cell ->
                            TableColumn(id = "col-$idx", headerText = cell.toPlainText())
                        }
                    )
                }
                if (block.rows.isNotEmpty()) {
                    table.setRows(
                        block.rows.mapIndexed { rIdx, rowCells ->
                            TableRow(
                                id = "row-$rIdx",
                                cells = rowCells.map { cell -> TableCell(cell.toPlainText()) }
                            )
                        }
                    )
                }
                root.addChild(table)
            }
            is WysiwygDividerBlock -> {
                root.addClass("wysiwyg-divider")
                root.addChild(Divider())
            }
            is WysiwygEmbeddedComponentBlock -> {
                root.addClass("wysiwyg-embedded-block")
                root.setAttribute("data-wysiwyg-slot", block.slotKey)
                root.addChild(block.component)
            }
        }
        return root
    }

    private fun obtainContainer(blockIndex: Int): StyledContainer {
        val reused = if (recycledLineContainers.isNotEmpty()) recycledLineContainers.removeLast() else null
        return (reused ?: StyledContainer(classPrefix = "wysiwyg-block", tagName = "genericui:wysiwyg-block")).apply {
            clearChildren()
            setClass("wysiwyg-block")
            setAttribute("data-block-index", blockIndex.toString())
        }
    }

    private fun createLineContainer(wrapLines: Boolean): AbstractContainer {
        return if (wrapLines) {
            FlexBox().apply {
                flexWrap = FlexWrap.WRAP
                style.flexDirection = FlexDirection.ROW
                bootstrap.alignItems = AlignItems.CENTER
                addClass("wysiwyg-line", "wysiwyg-line-wrap")
            }
        } else {
            HStack(gapPx = 0).apply {
                flexWrap = FlexWrap.NOWRAP
                bootstrap.alignItems = AlignItems.CENTER
                addClass("wysiwyg-line", "wysiwyg-line-nowrap")
            }
        }
    }

    private fun mergeBlockRuns(
        blockIndex: Int,
        runs: List<WysiwygInlineNode>,
        plainText: String,
        decorator: WysiwygTextDecorator?,
        selectionRange: IntRange?,
        caretOffset: Int?
    ): List<WysiwygMergedSegment> {
        val decorations = decorator?.decorate(blockIndex, plainText).orEmpty()
        return WysiwygSpanMerger.merge(
            runs = runs,
            decorations = decorations,
            selectionRange = selectionRange,
            caretOffset = caretOffset
        )
    }

    private fun createComponentForSegment(
        segment: WysiwygMergedSegment,
        defaultFontFamily: String?,
        defaultFontSizePx: Float?,
        onSegmentPointerDown: ((offset: Int) -> Unit)?
    ): AbstractComponent = when (segment) {
        is WysiwygMergedSegment.CaretSegment -> createCaretComponent()
        is WysiwygMergedSegment.ComponentSegment -> StyledContainer(
            classPrefix = "wysiwyg-inline-component",
            tagName = "genericui:wysiwyg-inline-component"
        ).apply {
            setAttribute("data-wysiwyg-slot", segment.component.slotKey)
            if (segment.isSelected) {
                addClass("wysiwyg-selection")
            }
            addChild(segment.component.component)
            if (onSegmentPointerDown != null) {
                setOnPointerDown { onSegmentPointerDown(segment.startOffset) }
            }
        }
        is WysiwygMergedSegment.TextSegment -> {
            val inlineStyle = segment.style
            Text(text = segment.text).apply {
                addClass("wysiwyg-run")
                for (cls in segment.cssClasses) {
                    addClass(cls)
                }
                if (segment.isSelected) {
                    addClass("wysiwyg-selection")
                }
                if (inlineStyle.inlineCode) {
                    addClass("wysiwyg-inline-code")
                }
                if (!inlineStyle.linkHref.isNullOrBlank()) {
                    addClass("wysiwyg-link")
                }
                when (inlineStyle.underlineDecoration) {
                    WysiwygUnderlineStyle.SOLID -> addClass("wysiwyg-underline-solid")
                    WysiwygUnderlineStyle.WAVY -> {
                        val isWarning = inlineStyle.underlineColor?.let { it.r >= 200 && it.g >= 120 && it.b < 80 } == true
                        addClass(if (isWarning) "wysiwyg-underline-wavy-warning" else "wysiwyg-underline-wavy-error")
                    }
                    WysiwygUnderlineStyle.DOTTED -> addClass("wysiwyg-underline-dotted")
                    WysiwygUnderlineStyle.DASHED -> addClass("wysiwyg-underline-dashed")
                    WysiwygUnderlineStyle.NONE -> {
                        if (inlineStyle.underline) {
                            addClass("wysiwyg-underline-solid")
                        }
                    }
                }
                style.update {
                    inlineStyle.foregroundColor?.let { color = it }
                    inlineStyle.backgroundColor?.let { backgroundColor = it }
                    if (inlineStyle.bold) {
                        fontWeight = FontWeight.BOLD
                    }
                    if (inlineStyle.italic) {
                        fontStyle = CssFontStyle.ITALIC
                    }
                    if (inlineStyle.strikethrough) {
                        textDecoration = CssTextDecoration.LINE_THROUGH
                    } else if (inlineStyle.underline || inlineStyle.underlineDecoration == WysiwygUnderlineStyle.SOLID) {
                        textDecoration = CssTextDecoration.UNDERLINE
                    }
                    val resolvedFamily = inlineStyle.fontFamily ?: defaultFontFamily
                    if (resolvedFamily != null) {
                        fontFamily = CssFontFamily.parse(resolvedFamily)
                    }
                    val resolvedSize = inlineStyle.fontSizePx ?: defaultFontSizePx
                    if (resolvedSize != null) {
                        fontSize = CssLength.px(resolvedSize)
                    }
                    val uColor = inlineStyle.underlineColor
                    if (uColor != null && inlineStyle.underlineDecoration != WysiwygUnderlineStyle.NONE) {
                        borderBottomColor = uColor
                        if (inlineStyle.underlineDecoration != WysiwygUnderlineStyle.SOLID) {
                            borderBottomWidth = CssLength.px(2)
                            borderBottomStyle = when (inlineStyle.underlineDecoration) {
                                WysiwygUnderlineStyle.DASHED -> CssBorderStyle.DASHED
                                WysiwygUnderlineStyle.DOTTED, WysiwygUnderlineStyle.WAVY -> CssBorderStyle.DOTTED
                                else -> CssBorderStyle.SOLID
                            }
                        }
                    }
                }
                if (!segment.tooltipText.isNullOrBlank()) {
                    tooltipText = segment.tooltipText
                }
                if (onSegmentPointerDown != null) {
                    setOnPointerDown { onSegmentPointerDown(segment.startOffset) }
                }
            }
        }
    }

    private fun createCaretComponent(): StyledComponent =
        StyledComponent(classPrefix = "wysiwyg-caret", tagName = "genericui:wysiwyg-caret")

    private fun selectionRangeForBlock(
        blockIndex: Int,
        blockLen: Int,
        selection: WysiwygSelection?
    ): IntRange? {
        if (selection == null || selection.isCollapsed) return null
        val start = selection.start
        val end = selection.end
        if (blockIndex < start.blockIndex || blockIndex > end.blockIndex) return null
        val localStart = if (blockIndex == start.blockIndex) start.offset.coerceIn(0, blockLen) else 0
        val localEnd = if (blockIndex == end.blockIndex) end.offset.coerceIn(0, blockLen) else blockLen
        return if (localStart < localEnd) localStart until localEnd else null
    }
}
