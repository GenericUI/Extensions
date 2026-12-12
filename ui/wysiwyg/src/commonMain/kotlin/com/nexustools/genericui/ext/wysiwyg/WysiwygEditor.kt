package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.lazy.LazyColumn
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.style.css.CssLength

/**
 * Multi-line virtualized rich document and programmatic code-surface editor [Composite]
 * built strictly from GenericUI native components (`LazyColumn` for `PROGRAMMATIC_STYLED`,
 * `ScrollView` + `VStack` for `USER_STYLED`, plus a 1×1 `StyledTextField` IME proxy).
 */
open class WysiwygEditor(
    initialText: String = "",
    mode: WysiwygEditMode = WysiwygEditMode.USER_STYLED,
    focusStyleMode: WysiwygFocusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY,
    decorator: WysiwygTextDecorator? = null,
    wrapLines: Boolean = (mode == WysiwygEditMode.USER_STYLED)
) : Composite(
    classPrefix = "wysiwyg-editor",
    tagName = "genericui:wysiwyg-editor"
) {
    val document: WysiwygDocument = WysiwygDocument().apply {
        if (initialText.isNotEmpty()) {
            setText(initialText, recordUndo = false)
        }
    }

    val commandController: WysiwygCommandController = WysiwygCommandController(
        document = document,
        editMode = mode
    )

    private val renderer = WysiwygBlockViewRenderer()

    private val lazyViewport: LazyColumn = LazyColumn(
        estimatedItemHeightPx = 22f,
        overscanItems = 6
    ).apply {
        addClass("wysiwyg-viewport")
        style.width = CssLength.PERCENT_100
        style.height = CssLength.PERCENT_100
    }

    private val richContentStack: VStack = VStack(gapPx = 4).apply {
        style.width = CssLength.PERCENT_100
    }

    private val richScrollView: ScrollView = ScrollView().apply {
        addClass("wysiwyg-viewport")
        style.width = CssLength.PERCENT_100
        style.height = CssLength.PERCENT_100
        addChild(richContentStack)
    }

    /**
     * Hidden 1×1 IME proxy allowing native OS IME candidate windows and mobile soft keyboards
     * to compose and commit text directly into [document].
     */
    val imeProxyField: StyledTextField = StyledTextField(
        value = "",
        placeholder = "",
        multilineMode = false,
        styledClassPrefix = "wysiwyg-ime-proxy"
    ).apply {
        addClass("wysiwyg-ime-proxy")
    }

    private var suppressImeProxySync: Boolean = false
    private var lastKnownBlockCount: Int = document.blockCount
    private var batchDepth: Int = 0
    private var pendingViewportRefresh: Boolean = false

    var mode: WysiwygEditMode = mode
        set(value) {
            if (field == value) return
            field = value
            commandController.editMode = value
            syncViewportMode()
            refreshViewport()
        }

    var focusStyleMode: WysiwygFocusStyleMode = focusStyleMode
        set(value) {
            if (field == value) return
            field = value
            refreshViewport()
        }

    var decorator: WysiwygTextDecorator? = decorator
        set(value) {
            if (field === value) return
            field = value
            refreshViewport()
        }

    var wrapLines: Boolean = wrapLines
        set(value) {
            if (field == value) return
            field = value
            refreshViewport()
        }

    var fontFamily: String? = null
        set(value) {
            if (field == value) return
            field = value
            refreshViewport()
        }

    var fontSizePx: Float = 14f
        set(value) {
            val clamped = value.coerceAtLeast(6f)
            if (field == clamped) return
            field = clamped
            refreshViewport()
        }

    var lineHeightPx: Float = 22f
        set(value) {
            val clamped = value.coerceAtLeast(10f)
            if (field == clamped) return
            field = clamped
            lazyViewport.estimatedItemExtentPx = clamped
            refreshViewport()
        }

    var tabSize: Int = 4

    var readOnly: Boolean
        get() = mode == WysiwygEditMode.READ_ONLY
        set(value) {
            mode = if (value) {
                WysiwygEditMode.READ_ONLY
            } else if (mode == WysiwygEditMode.READ_ONLY) {
                WysiwygEditMode.USER_STYLED
            } else {
                mode
            }
        }

    var text: String
        get() = document.getText()
        set(value) {
            setText(value, notifyListener = false)
        }

    var selection: WysiwygSelection
        get() = document.selection
        set(value) {
            document.setSelection(value)
        }

    val caretPosition: WysiwygDocPosition
        get() = document.selection.focus

    var onTextChanged: ((String) -> Unit)? = null
    var onSelectionChanged: ((WysiwygSelection) -> Unit)? = null
    var onFocusChanged: ((Boolean) -> Unit)? = null
    var onLineCountChanged: ((Int) -> Unit)? = null
    var onScrollChanged: ((firstVisibleBlockIndex: Int, scrollOffsetPx: Float) -> Unit)? = null
    var onLineHover: ((blockIndex: Int, offset: Int, pointerEvent: PointerEvent) -> Unit)? = null
    var onKeyInterceptor: ((KeyEvent) -> Boolean)? = null

    override val supportsFocus: Boolean
        get() = true

    override val isTextInputComponent: Boolean
        get() = true

    override var isFocused: Boolean
        get() = super.isFocused
        set(value) {
            val prev = super.isFocused
            super.isFocused = value
            val next = super.isFocused
            if (prev != next) {
                if (next) addClass("wysiwyg-focused") else removeClass("wysiwyg-focused")
                imeProxyField.isFocused = next
                refreshViewport()
                onFocusChanged?.invoke(next)
            }
        }

    init {
        WysiwygExtension.ensureStyleSheetRegistered()
        addClass("wysiwyg-editor")
        ignoreKeyEventsWhenTypingInTextInput = false

        imeProxyField.onValueChanged = { composed ->
            if (!suppressImeProxySync && composed.isNotEmpty()) {
                if (!readOnly) {
                    commandController.insertText(composed, coalesceKey = "ime")
                }
                suppressImeProxySync = true
                try {
                    imeProxyField.value = ""
                } finally {
                    suppressImeProxySync = false
                }
            }
        }

        imeProxyField.onKeyDown = { ev ->
            handleKeyEvent(ev)
        }

        setOnKeyDown { ev ->
            handleKeyEvent(ev)
        }

        setOnPointerDown {
            requestFocus()
        }

        document.addDocumentChangeListener { ev ->
            refreshViewport()
            if (ev.newBlockCount != lastKnownBlockCount) {
                lastKnownBlockCount = ev.newBlockCount
                onLineCountChanged?.invoke(ev.newBlockCount)
            }
            onTextChanged?.invoke(document.getText())
        }

        document.addSelectionChangeListener { sel ->
            if (!document.suppressSelectionViewportRefreshHint) {
                refreshViewport()
            }
            onSelectionChanged?.invoke(sel)
        }

        addCompositeChild(lazyViewport)
        addCompositeChild(richScrollView)
        addCompositeChild(imeProxyField)

        syncViewportMode()
        refreshViewport()
    }

    /**
     * Batches multiple property or document updates into a single viewport refresh.
     */
    fun batchUpdate(block: () -> Unit) {
        batchDepth++
        try {
            block()
        } finally {
            batchDepth--
            if (batchDepth == 0 && pendingViewportRefresh) {
                pendingViewportRefresh = false
                refreshViewport()
            }
        }
    }

    fun setText(newText: String, notifyListener: Boolean = false) {
        val prevCount = document.blockCount
        batchUpdate {
            document.setText(newText, recordUndo = false)
            lastKnownBlockCount = document.blockCount
            pendingViewportRefresh = true
        }
        if (notifyListener) {
            if (document.blockCount != prevCount) {
                onLineCountChanged?.invoke(document.blockCount)
            }
            onTextChanged?.invoke(document.getText())
        }
    }

    fun setCaretPosition(position: WysiwygDocPosition, clearSelection: Boolean = true) {
        document.setCaretPosition(position, clearSelection = clearSelection)
    }

    fun setSelectionRange(range: WysiwygSelection) {
        document.setSelection(range)
    }

    fun requestFocus() {
        isFocused = true
    }

    fun clearFocus() {
        isFocused = false
    }

    fun refreshDecorations() {
        refreshViewport()
    }

    fun scrollToBlock(blockIndex: Int) {
        val clamped = blockIndex.coerceIn(0, (document.blockCount - 1).coerceAtLeast(0))
        if (usesVirtualizedViewport()) {
            lazyViewport.scrollToIndex(clamped)
            onScrollChanged?.invoke(clamped, lazyViewport.scrollOffsetPx)
        } else {
            val targetY = (clamped * lineHeightPx).toInt()
            richScrollView.scrollTo(0, targetY, smooth = false)
            onScrollChanged?.invoke(clamped, targetY.toFloat())
        }
    }

    fun onViewportScrolled(scrollOffsetPx: Float, viewportExtentPx: Float) {
        if (usesVirtualizedViewport()) {
            val window = lazyViewport.onViewportChanged(scrollOffsetPx, viewportExtentPx)
            onScrollChanged?.invoke(window.firstVisibleIndex, scrollOffsetPx)
        }
    }

    fun visibleBlockIndices(): IntRange {
        if (document.blockCount <= 0) return IntRange.EMPTY
        return if (usesVirtualizedViewport()) {
            val win = lazyViewport.activeViewportWindow
            if (win.activeCount > 0) {
                win.firstVisibleIndex..win.lastVisibleIndex
            } else {
                0..(document.blockCount - 1).coerceAtMost(30)
            }
        } else {
            0 until document.blockCount
        }
    }

    fun renderedLineCount(): Int =
        if (usesVirtualizedViewport()) lazyViewport.loadedItemCount else richContentStack.children.size

    fun renderedSegmentsForBlock(blockIndex: Int): List<WysiwygMergedSegment> {
        val block = document.getBlock(blockIndex) ?: return emptyList()
        val runs = WysiwygDocument.runsForBlock(block)
        val decs = decorator?.decorate(blockIndex, block.toPlainText()).orEmpty()
        val sel = selection
        val blockLen = block.textLength
        val blockSelRange = if (!sel.isCollapsed && blockIndex in sel.start.blockIndex..sel.end.blockIndex) {
            val s = if (blockIndex == sel.start.blockIndex) sel.start.offset.coerceIn(0, blockLen) else 0
            val e = if (blockIndex == sel.end.blockIndex) sel.end.offset.coerceIn(0, blockLen) else blockLen
            if (s < e) s until e else null
        } else {
            null
        }
        val caretOff = if (isFocused && sel.isCollapsed && sel.focus.blockIndex == blockIndex) {
            sel.focus.offset.coerceIn(0, blockLen)
        } else {
            null
        }
        return WysiwygSpanMerger.merge(runs, decs, blockSelRange, caretOff)
    }

    fun undo(): Boolean = commandController.undo()

    fun redo(): Boolean = commandController.redo()

    fun copySelectionToClipboard(): String? {
        val selected = document.getSelectedText()
        if (selected.isEmpty()) return null
        WysiwygPlatformClipboard.setText(selected)
        return selected
    }

    fun cutSelectionToClipboard(): String? {
        if (readOnly) return null
        val copied = copySelectionToClipboard() ?: return null
        document.applyTransaction(WysiwygTransaction.DeleteRange(document.selection))
        return copied
    }

    fun pasteFromClipboard(): Boolean {
        if (readOnly) return false
        val clip = WysiwygPlatformClipboard.getText() ?: return false
        return commandController.insertText(clip)
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (!isEnabled) return false
        if (onKeyInterceptor?.invoke(event) == true) {
            return true
        }

        if (event.isCommandOrCtrl) {
            when (event.key.lowercase()) {
                "a" -> {
                    commandController.selectAll()
                    return true
                }
                "c" -> {
                    copySelectionToClipboard()
                    return true
                }
                "x" -> {
                    cutSelectionToClipboard()
                    return true
                }
                "v" -> {
                    return pasteFromClipboard()
                }
                "z" -> {
                    return if (event.shiftKey) redo() else undo()
                }
                "y" -> {
                    return redo()
                }
                "b" -> return commandController.toggleBold()
                "i" -> return commandController.toggleItalic()
                "u" -> return commandController.toggleUnderline()
                "`" -> return commandController.toggleInlineCode()
            }
        }

        return when (event.key) {
            "ArrowLeft" -> {
                moveCaretHorizontal(-1, extendSelection = event.shiftKey)
                true
            }
            "ArrowRight" -> {
                moveCaretHorizontal(1, extendSelection = event.shiftKey)
                true
            }
            "ArrowUp" -> {
                moveCaretVertical(-1, extendSelection = event.shiftKey)
                true
            }
            "ArrowDown" -> {
                moveCaretVertical(1, extendSelection = event.shiftKey)
                true
            }
            "Home" -> {
                document.setCaretPosition(WysiwygDocPosition(caretPosition.blockIndex, 0), clearSelection = !event.shiftKey)
                true
            }
            "End" -> {
                val len = document.getBlock(caretPosition.blockIndex)?.textLength ?: 0
                document.setCaretPosition(WysiwygDocPosition(caretPosition.blockIndex, len), clearSelection = !event.shiftKey)
                true
            }
            "Backspace" -> commandController.deleteBackward()
            "Delete" -> commandController.deleteForward()
            "Enter" -> commandController.insertNewline()
            "Tab" -> commandController.insertText(" ".repeat(tabSize.coerceAtLeast(1)))
            else -> {
                if (event.key.length == 1 && !event.isCommandOrCtrl && !event.altKey) {
                    commandController.insertText(event.key, coalesceKey = if (event.key[0].isWhitespace()) null else "typing")
                } else {
                    false
                }
            }
        }
    }

    private fun moveCaretHorizontal(delta: Int, extendSelection: Boolean) {
        val cur = caretPosition
        val nextPos = if (delta < 0) {
            if (cur.offset > 0) {
                WysiwygDocPosition(cur.blockIndex, cur.offset - 1)
            } else if (cur.blockIndex > 0) {
                val prevLen = document.getBlock(cur.blockIndex - 1)?.textLength ?: 0
                WysiwygDocPosition(cur.blockIndex - 1, prevLen)
            } else {
                cur
            }
        } else {
            val curLen = document.getBlock(cur.blockIndex)?.textLength ?: 0
            if (cur.offset < curLen) {
                WysiwygDocPosition(cur.blockIndex, cur.offset + 1)
            } else if (cur.blockIndex < document.blockCount - 1) {
                WysiwygDocPosition(cur.blockIndex + 1, 0)
            } else {
                cur
            }
        }
        document.setCaretPosition(nextPos, clearSelection = !extendSelection)
    }

    private fun moveCaretVertical(deltaLines: Int, extendSelection: Boolean) {
        val cur = caretPosition
        val targetBlock = (cur.blockIndex + deltaLines).coerceIn(0, (document.blockCount - 1).coerceAtLeast(0))
        val targetLen = document.getBlock(targetBlock)?.textLength ?: 0
        document.setCaretPosition(
            WysiwygDocPosition(targetBlock, cur.offset.coerceIn(0, targetLen)),
            clearSelection = !extendSelection
        )
    }

    private fun usesVirtualizedViewport(): Boolean =
        mode == WysiwygEditMode.PROGRAMMATIC_STYLED

    private fun syncViewportMode() {
        val virtualized = usesVirtualizedViewport()
        if (lazyViewport.isVisible != virtualized) {
            lazyViewport.isVisible = virtualized
        }
        if (richScrollView.isVisible != !virtualized) {
            richScrollView.isVisible = !virtualized
        }
    }

    private fun refreshViewport() {
        if (batchDepth > 0) {
            pendingViewportRefresh = true
            return
        }
        val blocks = document.getBlocks()
        val activeDecorator = if (focusStyleMode == WysiwygFocusStyleMode.PLAIN_ON_FOCUS && isFocused) null else decorator
        val showCaret = isFocused
        if (usesVirtualizedViewport()) {
            lazyViewport.setItems(
                count = blocks.size,
                onLoadItem = { index ->
                    val block = document.getBlock(index) ?: WysiwygParagraphBlock("empty-$index")
                    renderSingleBlock(index, block, activeDecorator, showCaret)
                },
                onUnloadItem = { _, component ->
                    (component as? com.nexustools.genericui.component.layout.styled.StyledContainer)?.let {
                        renderer.recycleLineContainer(it)
                    }
                }
            )
        } else {
            richContentStack.clearChildren()
            blocks.forEachIndexed { index, block ->
                richContentStack.addChild(renderSingleBlock(index, block, activeDecorator, showCaret))
            }
        }
    }

    private fun renderSingleBlock(
        index: Int,
        block: WysiwygBlock,
        activeDecorator: WysiwygTextDecorator?,
        showCaret: Boolean
    ): AbstractComponent {
        val view = renderer.renderBlock(
            blockIndex = index,
            block = block,
            decorator = activeDecorator,
            selection = selection,
            showCaret = showCaret,
            wrapLines = wrapLines,
            defaultFontFamily = fontFamily,
            defaultFontSizePx = fontSizePx,
            lineHeightPx = lineHeightPx,
            onTaskCheckedChanged = { itemIdx, checked ->
                if (!readOnly && block is WysiwygListBlock) {
                    val updatedItems = block.items.mapIndexed { idx, item ->
                        if (idx == itemIdx) item.copy(checked = checked) else item
                    }
                    document.applyTransaction(
                        WysiwygTransaction.SetBlockType(index) { block.copy(items = updatedItems) }
                    )
                }
            },
            onBlockPointerDown = { bIdx, off ->
                requestFocus()
                document.setCaretPosition(WysiwygDocPosition(bIdx, off), clearSelection = true)
            }
        )
        view.setOnPointerMove { pointerEvent ->
            onLineHover?.invoke(index, 0, pointerEvent)
        }
        return view
    }
}
