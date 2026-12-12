package com.nexustools.genericui.ext.wysiwyg

import kotlin.time.TimeSource

/**
 * Observable rich-text and programmatic plain-text document model supporting block-level GenericUI
 * components, inline components, atomic [WysiwygTransaction]s, and coalescing undo/redo history.
 */
class WysiwygDocument(
    initialBlocks: List<WysiwygBlock> = listOf(WysiwygParagraphBlock(id = "block-0"))
) {
    private val blocks: MutableList<WysiwygBlock> = initialBlocks.ifEmpty {
        listOf(WysiwygParagraphBlock(id = "block-0"))
    }.toMutableList()

    private val clockOrigin = TimeSource.Monotonic.markNow()
    private var nextBlockIdCounter: Long = blocks.size.toLong() + 1L

    val history: WysiwygHistoryStack = WysiwygHistoryStack()

    private val documentChangeListeners = mutableListOf<(WysiwygDocumentChangeEvent) -> Unit>()
    private val selectionChangeListeners = mutableListOf<(WysiwygSelection) -> Unit>()

    var selection: WysiwygSelection = WysiwygSelection.ZERO
        private set

    internal var suppressSelectionViewportRefreshHint: Boolean = false
        private set

    val blockCount: Int
        get() = blocks.size

    var plainText: String
        get() = getText()
        set(value) {
            setText(value, recordUndo = false)
        }

    fun getBlocks(): List<WysiwygBlock> = blocks.toList()

    fun getBlock(blockIndex: Int): WysiwygBlock? = blocks.getOrNull(blockIndex)

    fun getText(): String = blocks.joinToString(separator = "\n") { it.toPlainText() }

    fun getLineCount(): Int = blocks.size

    fun getLineText(blockIndex: Int): String = blocks.getOrNull(blockIndex)?.toPlainText().orEmpty()

    fun setText(newText: String, recordUndo: Boolean = false) {
        val prevCount = blocks.size
        if (recordUndo) {
            history.record(
                WysiwygHistoryStack.Snapshot(
                    blocks = blocks.toList(),
                    selection = selection,
                    coalesceKey = null,
                    timestampMs = nowMs()
                )
            )
        }
        val normalized = newText.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        blocks.clear()
        for (line in lines) {
            val runs = if (line.isEmpty()) emptyList() else listOf(WysiwygTextRun(line))
            blocks.add(WysiwygParagraphBlock(id = nextId("block"), runs = runs))
        }
        if (blocks.isEmpty()) {
            blocks.add(WysiwygParagraphBlock(id = nextId("block")))
        }
        selection = clampSelection(selection)
        notifyDocumentChanged(0 until blocks.size, prevCount, null)
    }

    fun setSelection(newSelection: WysiwygSelection, notify: Boolean = true) {
        val clamped = clampSelection(newSelection)
        if (clamped == selection) return
        selection = clamped
        if (notify) {
            notifySelectionChanged(clamped)
        }
    }

    fun setCaretPosition(position: WysiwygDocPosition, clearSelection: Boolean = true, notify: Boolean = true) {
        val clamped = clampPosition(position)
        val next = if (clearSelection) {
            WysiwygSelection.collapsed(clamped)
        } else {
            WysiwygSelection(anchor = clampPosition(selection.anchor), focus = clamped)
        }
        setSelection(next, notify = notify)
    }

    fun selectAll(notify: Boolean = true) {
        val lastIdx = (blocks.size - 1).coerceAtLeast(0)
        val lastLen = blocks.getOrNull(lastIdx)?.textLength ?: 0
        setSelection(
            WysiwygSelection(
                anchor = WysiwygDocPosition.ZERO,
                focus = WysiwygDocPosition(lastIdx, lastLen)
            ),
            notify = notify
        )
    }

    fun clampPosition(position: WysiwygDocPosition): WysiwygDocPosition {
        if (blocks.isEmpty()) return WysiwygDocPosition.ZERO
        val bIdx = position.blockIndex.coerceIn(0, blocks.lastIndex)
        val maxOff = blocks[bIdx].textLength.coerceAtLeast(0)
        return WysiwygDocPosition(bIdx, position.offset.coerceIn(0, maxOff))
    }

    fun clampSelection(sel: WysiwygSelection): WysiwygSelection =
        WysiwygSelection(
            anchor = clampPosition(sel.anchor),
            focus = clampPosition(sel.focus)
        )

    fun getSelectedText(range: WysiwygSelection = selection): String {
        val start = clampPosition(range.start)
        val end = clampPosition(range.end)
        if (start == end) return ""
        if (start.blockIndex == end.blockIndex) {
            val txt = getLineText(start.blockIndex)
            return txt.substring(start.offset.coerceIn(0, txt.length), end.offset.coerceIn(0, txt.length))
        }
        val sb = StringBuilder()
        for (i in start.blockIndex..end.blockIndex) {
            val txt = getLineText(i)
            when (i) {
                start.blockIndex -> sb.append(txt.substring(start.offset.coerceIn(0, txt.length)))
                end.blockIndex -> sb.append('\n').append(txt.substring(0, end.offset.coerceIn(0, txt.length)))
                else -> sb.append('\n').append(txt)
            }
        }
        return sb.toString()
    }

    fun applyTransaction(
        tx: WysiwygTransaction,
        recordUndo: Boolean = true,
        coalesceKey: String? = null
    ): WysiwygSelection {
        val prevCount = blocks.size
        if (recordUndo) {
            history.record(
                WysiwygHistoryStack.Snapshot(
                    blocks = blocks.toList(),
                    selection = selection,
                    coalesceKey = coalesceKey,
                    timestampMs = nowMs()
                )
            )
        }
        val affected = when (tx) {
            is WysiwygTransaction.InsertText -> applyInsertText(tx.position, tx.text)
            is WysiwygTransaction.DeleteRange -> applyDeleteRange(tx.range)
            is WysiwygTransaction.ReplaceRange -> applyReplaceRange(tx.range, tx.text)
            is WysiwygTransaction.ToggleMark -> applyToggleMark(tx.range, tx.applyStyle, tx.hasMark)
            is WysiwygTransaction.SetBlockType -> applySetBlockType(tx.blockIndex, tx.targetBlock)
            is WysiwygTransaction.SetBlockAlignment -> applySetBlockAlignment(tx.blockIndex, tx.alignment)
            is WysiwygTransaction.InsertInlineComponent -> applyInsertInlineComponent(tx.position, tx.component)
            is WysiwygTransaction.InsertBlockComponent -> applyInsertBlockComponent(tx.blockIndex, tx.block)
            is WysiwygTransaction.ReplaceBlocks -> applyReplaceBlocks(tx.blocks, tx.selection)
        }
        ensureNonEmptyDocument()
        selection = clampSelection(selection)
        notifyDocumentChanged(affected, prevCount, tx)
        suppressSelectionViewportRefreshHint = true
        try {
            notifySelectionChanged(selection)
        } finally {
            suppressSelectionViewportRefreshHint = false
        }
        return selection
    }

    fun undo(): Boolean {
        val prevCount = blocks.size
        val current = WysiwygHistoryStack.Snapshot(
            blocks = blocks.toList(),
            selection = selection,
            timestampMs = nowMs()
        )
        val restored = history.undo(current) ?: return false
        blocks.clear()
        blocks.addAll(restored.blocks.ifEmpty { listOf(WysiwygParagraphBlock(id = nextId("block"))) })
        selection = clampSelection(restored.selection)
        notifyDocumentChanged(0 until blocks.size, prevCount, null)
        suppressSelectionViewportRefreshHint = true
        try {
            notifySelectionChanged(selection)
        } finally {
            suppressSelectionViewportRefreshHint = false
        }
        return true
    }

    fun redo(): Boolean {
        val prevCount = blocks.size
        val current = WysiwygHistoryStack.Snapshot(
            blocks = blocks.toList(),
            selection = selection,
            timestampMs = nowMs()
        )
        val restored = history.redo(current) ?: return false
        blocks.clear()
        blocks.addAll(restored.blocks.ifEmpty { listOf(WysiwygParagraphBlock(id = nextId("block"))) })
        selection = clampSelection(restored.selection)
        notifyDocumentChanged(0 until blocks.size, prevCount, null)
        suppressSelectionViewportRefreshHint = true
        try {
            notifySelectionChanged(selection)
        } finally {
            suppressSelectionViewportRefreshHint = false
        }
        return true
    }

    fun addDocumentChangeListener(listener: (WysiwygDocumentChangeEvent) -> Unit) {
        if (listener !in documentChangeListeners) {
            documentChangeListeners.add(listener)
        }
    }

    fun removeDocumentChangeListener(listener: (WysiwygDocumentChangeEvent) -> Unit) {
        documentChangeListeners.remove(listener)
    }

    fun addSelectionChangeListener(listener: (WysiwygSelection) -> Unit) {
        if (listener !in selectionChangeListeners) {
            selectionChangeListeners.add(listener)
        }
    }

    fun removeSelectionChangeListener(listener: (WysiwygSelection) -> Unit) {
        selectionChangeListeners.remove(listener)
    }

    private fun applyInsertText(position: WysiwygDocPosition, rawText: String): IntRange {
        val pos = clampPosition(position)
        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.isEmpty()) {
            selection = WysiwygSelection.collapsed(pos)
            return pos.blockIndex..pos.blockIndex
        }
        val block = blocks[pos.blockIndex]
        if (block is WysiwygCodeBlock) {
            val oldText = block.text
            val off = pos.offset.coerceIn(0, oldText.length)
            val updated = oldText.substring(0, off) + normalized + oldText.substring(off)
            blocks[pos.blockIndex] = block.copy(text = updated)
            selection = WysiwygSelection.collapsed(WysiwygDocPosition(pos.blockIndex, off + normalized.length))
            return pos.blockIndex..pos.blockIndex
        }

        val lines = normalized.split('\n')
        val runs = runsForBlock(block)
        val inheritedStyle = styleAtOffset(runs, pos.offset)

        if (lines.size == 1) {
            val inserted = listOf(WysiwygTextRun(lines[0], style = inheritedStyle))
            val updatedRuns = replaceRunsRange(runs, pos.offset, pos.offset, inserted)
            blocks[pos.blockIndex] = withUpdatedRuns(block, updatedRuns)
            selection = WysiwygSelection.collapsed(WysiwygDocPosition(pos.blockIndex, pos.offset + lines[0].length))
            return pos.blockIndex..pos.blockIndex
        }

        val prefixRuns = extractRunsRange(runs, 0, pos.offset)
        val suffixRuns = extractRunsRange(runs, pos.offset, block.textLength)

        val firstRuns = normalizeRuns(
            prefixRuns + if (lines.first().isEmpty()) emptyList() else listOf(WysiwygTextRun(lines.first(), style = inheritedStyle))
        )
        blocks[pos.blockIndex] = withUpdatedRuns(block, firstRuns)

        var insertIndex = pos.blockIndex + 1
        for (i in 1 until lines.lastIndex) {
            val midText = lines[i]
            val midRuns = if (midText.isEmpty()) emptyList() else listOf(WysiwygTextRun(midText, style = inheritedStyle))
            blocks.add(insertIndex, WysiwygParagraphBlock(id = nextId("block"), runs = midRuns, alignment = block.alignment))
            insertIndex++
        }

        val lastLineText = lines.last()
        val lastPrefix = if (lastLineText.isEmpty()) emptyList() else listOf(WysiwygTextRun(lastLineText, style = inheritedStyle))
        val lastRuns = normalizeRuns(lastPrefix + suffixRuns)
        val lastBlock = WysiwygParagraphBlock(id = nextId("block"), runs = lastRuns, alignment = block.alignment)
        blocks.add(insertIndex, lastBlock)
        selection = WysiwygSelection.collapsed(WysiwygDocPosition(insertIndex, lastLineText.length))
        return pos.blockIndex..insertIndex
    }

    private fun applyDeleteRange(range: WysiwygSelection): IntRange {
        val start = clampPosition(range.start)
        val end = clampPosition(range.end)
        if (start == end) {
            selection = WysiwygSelection.collapsed(start)
            return start.blockIndex..start.blockIndex
        }
        if (start.blockIndex == end.blockIndex) {
            val block = blocks[start.blockIndex]
            if (block is WysiwygCodeBlock) {
                val updated = block.text.substring(0, start.offset) + block.text.substring(end.offset)
                blocks[start.blockIndex] = block.copy(text = updated)
            } else {
                val runs = runsForBlock(block)
                val updatedRuns = replaceRunsRange(runs, start.offset, end.offset, emptyList())
                blocks[start.blockIndex] = withUpdatedRuns(block, updatedRuns)
            }
            selection = WysiwygSelection.collapsed(start)
            return start.blockIndex..start.blockIndex
        }

        val startBlock = blocks[start.blockIndex]
        val endBlock = blocks[end.blockIndex]
        val prefixRuns = extractRunsRange(runsForBlock(startBlock), 0, start.offset)
        val suffixRuns = extractRunsRange(runsForBlock(endBlock), end.offset, endBlock.textLength)
        val mergedRuns = normalizeRuns(prefixRuns + suffixRuns)
        blocks[start.blockIndex] = withUpdatedRuns(startBlock, mergedRuns)

        for (idx in end.blockIndex downTo (start.blockIndex + 1)) {
            blocks.removeAt(idx)
        }
        selection = WysiwygSelection.collapsed(start)
        return start.blockIndex..start.blockIndex
    }

    private fun applyReplaceRange(range: WysiwygSelection, text: String): IntRange {
        val start = clampPosition(range.start)
        val end = clampPosition(range.end)
        if (start != end) {
            applyDeleteRange(WysiwygSelection(start, end))
        }
        return if (text.isEmpty()) {
            selection = WysiwygSelection.collapsed(start)
            start.blockIndex..start.blockIndex
        } else {
            applyInsertText(start, text)
        }
    }

    private fun applyToggleMark(
        range: WysiwygSelection,
        applyStyle: (WysiwygInlineStyle, allHaveMark: Boolean) -> WysiwygInlineStyle,
        hasMark: (WysiwygInlineStyle) -> Boolean
    ): IntRange {
        val start = clampPosition(range.start)
        val end = clampPosition(range.end)
        if (start == end) {
            selection = WysiwygSelection(range.anchor, range.focus)
            return start.blockIndex..start.blockIndex
        }

        val allHave = evaluateMarkAcrossRange(start, end, hasMark)
        for (bIdx in start.blockIndex..end.blockIndex) {
            val block = blocks[bIdx]
            if (block is WysiwygDividerBlock || block is WysiwygEmbeddedComponentBlock || block is WysiwygCodeBlock) {
                continue
            }
            val blockLen = block.textLength
            val localStart = if (bIdx == start.blockIndex) start.offset else 0
            val localEnd = if (bIdx == end.blockIndex) end.offset else blockLen
            if (localStart >= localEnd) continue

            val runs = runsForBlock(block)
            val before = extractRunsRange(runs, 0, localStart)
            val target = extractRunsRange(runs, localStart, localEnd).map { node ->
                when (node) {
                    is WysiwygTextRun -> node.copy(style = applyStyle(node.style, allHave))
                    is WysiwygInlineComponent -> node.copy(style = applyStyle(node.style, allHave))
                }
            }
            val after = extractRunsRange(runs, localEnd, blockLen)
            blocks[bIdx] = withUpdatedRuns(block, normalizeRuns(before + target + after))
        }
        selection = WysiwygSelection(start, end)
        return start.blockIndex..end.blockIndex
    }

    private fun evaluateMarkAcrossRange(
        start: WysiwygDocPosition,
        end: WysiwygDocPosition,
        hasMark: (WysiwygInlineStyle) -> Boolean
    ): Boolean {
        var foundTextRun = false
        for (bIdx in start.blockIndex..end.blockIndex) {
            val block = blocks[bIdx]
            val localStart = if (bIdx == start.blockIndex) start.offset else 0
            val localEnd = if (bIdx == end.blockIndex) end.offset else block.textLength
            if (localStart >= localEnd) continue
            val slice = extractRunsRange(runsForBlock(block), localStart, localEnd)
            for (node in slice) {
                if (node is WysiwygTextRun && node.text.isNotEmpty()) {
                    foundTextRun = true
                    if (!hasMark(node.style)) return false
                }
            }
        }
        return foundTextRun
    }

    private fun applySetBlockType(
        blockIndex: Int,
        targetBlock: (WysiwygBlock) -> WysiwygBlock
    ): IntRange {
        val idx = blockIndex.coerceIn(0, blocks.lastIndex)
        blocks[idx] = targetBlock(blocks[idx])
        selection = clampSelection(selection)
        return idx..idx
    }

    private fun applySetBlockAlignment(
        blockIndex: Int,
        alignment: com.nexustools.genericui.enums.bootstrap.TextAlignment
    ): IntRange {
        val idx = blockIndex.coerceIn(0, blocks.lastIndex)
        val updated = when (val b = blocks[idx]) {
            is WysiwygParagraphBlock -> b.copy(alignment = alignment)
            is WysiwygHeadingBlock -> b.copy(alignment = alignment)
            is WysiwygCodeBlock -> b.copy(alignment = alignment)
            is WysiwygBlockquoteBlock -> b.copy(alignment = alignment)
            is WysiwygListBlock -> b.copy(alignment = alignment)
            is WysiwygTableBlock -> b.copy(alignment = alignment)
            is WysiwygDividerBlock -> b.copy(alignment = alignment)
            is WysiwygEmbeddedComponentBlock -> b.copy(alignment = alignment)
        }
        blocks[idx] = updated
        return idx..idx
    }

    private fun applyInsertInlineComponent(
        position: WysiwygDocPosition,
        component: WysiwygInlineComponent
    ): IntRange {
        val pos = clampPosition(position)
        val block = blocks[pos.blockIndex]
        val runs = runsForBlock(block)
        val updatedRuns = replaceRunsRange(runs, pos.offset, pos.offset, listOf(component))
        blocks[pos.blockIndex] = withUpdatedRuns(block, updatedRuns)
        selection = WysiwygSelection.collapsed(
            WysiwygDocPosition(pos.blockIndex, pos.offset + component.plainTextLength)
        )
        return pos.blockIndex..pos.blockIndex
    }

    private fun applyInsertBlockComponent(
        blockIndex: Int,
        block: WysiwygBlock
    ): IntRange {
        val idx = blockIndex.coerceIn(0, blocks.size)
        blocks.add(idx, block)
        selection = WysiwygSelection.collapsed(WysiwygDocPosition(idx, 0))
        return idx..blocks.lastIndex
    }

    private fun applyReplaceBlocks(
        newBlocks: List<WysiwygBlock>,
        newSelection: WysiwygSelection
    ): IntRange {
        blocks.clear()
        if (newBlocks.isEmpty()) {
            blocks.add(WysiwygParagraphBlock(id = nextId("block")))
        } else {
            blocks.addAll(newBlocks)
        }
        selection = clampSelection(newSelection)
        return 0..blocks.lastIndex
    }

    private fun ensureNonEmptyDocument() {
        if (blocks.isEmpty()) {
            blocks.add(WysiwygParagraphBlock(id = nextId("block")))
        }
    }

    private fun notifyDocumentChanged(
        affected: IntRange,
        previousBlockCount: Int,
        transaction: WysiwygTransaction?
    ) {
        if (documentChangeListeners.isEmpty()) return
        val event = WysiwygDocumentChangeEvent(
            affectedBlockRange = affected,
            previousBlockCount = previousBlockCount,
            newBlockCount = blocks.size,
            selection = selection,
            transaction = transaction
        )
        for (listener in documentChangeListeners.toList()) {
            listener(event)
        }
    }

    private fun notifySelectionChanged(sel: WysiwygSelection) {
        for (listener in selectionChangeListeners.toList()) {
            listener(sel)
        }
    }

    private fun nextId(prefix: String): String {
        val seq = nextBlockIdCounter++
        return "$prefix-$seq"
    }

    private fun nowMs(): Long = clockOrigin.elapsedNow().inWholeMilliseconds

    companion object {
        /**
         * Extracts the underlying inline node list for any [WysiwygBlock].
         */
        fun runsForBlock(block: WysiwygBlock): List<WysiwygInlineNode> = when (block) {
            is WysiwygParagraphBlock -> block.runs
            is WysiwygHeadingBlock -> block.runs
            is WysiwygCodeBlock -> if (block.text.isEmpty()) emptyList() else listOf(WysiwygTextRun(block.text))
            is WysiwygBlockquoteBlock -> block.children.flatMap { child ->
                runsForBlock(child)
            }
            is WysiwygListBlock -> buildList {
                block.items.forEachIndexed { idx, item ->
                    if (idx > 0) add(WysiwygTextRun("\n"))
                    addAll(item.runs)
                }
            }
            is WysiwygTableBlock -> {
                val txt = block.toPlainText()
                if (txt.isEmpty()) emptyList() else listOf(WysiwygTextRun(txt))
            }
            is WysiwygDividerBlock, is WysiwygEmbeddedComponentBlock -> emptyList()
        }

        private fun withUpdatedRuns(block: WysiwygBlock, newRuns: List<WysiwygInlineNode>): WysiwygBlock {
            val normalized = normalizeRuns(newRuns)
            return when (block) {
                is WysiwygParagraphBlock -> block.copy(runs = normalized)
                is WysiwygHeadingBlock -> block.copy(runs = normalized)
                is WysiwygCodeBlock -> block.copy(text = normalized.joinToString("") { it.toPlainText() })
                is WysiwygBlockquoteBlock -> block.copy(
                    children = listOf(WysiwygParagraphBlock(id = "${block.id}-p0", runs = normalized, alignment = block.alignment))
                )
                is WysiwygListBlock -> {
                    val splitItems = splitRunsByNewline(normalized, block.items)
                    block.copy(items = splitItems)
                }
                is WysiwygTableBlock, is WysiwygDividerBlock, is WysiwygEmbeddedComponentBlock -> block
            }
        }

        private fun splitRunsByNewline(
            runs: List<WysiwygInlineNode>,
            existingItems: List<WysiwygListItem>
        ): List<WysiwygListItem> {
            val buckets = mutableListOf<MutableList<WysiwygInlineNode>>(mutableListOf())
            for (node in runs) {
                when (node) {
                    is WysiwygInlineComponent -> buckets.last().add(node)
                    is WysiwygTextRun -> {
                        val parts = node.text.split('\n')
                        parts.forEachIndexed { idx, part ->
                            if (idx > 0) {
                                buckets.add(mutableListOf())
                            }
                            if (part.isNotEmpty()) {
                                buckets.last().add(node.copy(text = part))
                            }
                        }
                    }
                }
            }
            return buckets.mapIndexed { idx, bucket ->
                val template = existingItems.getOrNull(idx)
                WysiwygListItem(
                    id = template?.id ?: "item-$idx",
                    runs = normalizeRuns(bucket),
                    checked = template?.checked,
                    indentLevel = template?.indentLevel ?: 0
                )
            }
        }

        fun extractRunsRange(
            runs: List<WysiwygInlineNode>,
            startOffset: Int,
            endOffset: Int
        ): List<WysiwygInlineNode> {
            if (startOffset >= endOffset || runs.isEmpty()) return emptyList()
            val out = mutableListOf<WysiwygInlineNode>()
            var cursor = 0
            for (node in runs) {
                val len = node.plainTextLength
                val nodeEnd = cursor + len
                if (nodeEnd > startOffset && cursor < endOffset) {
                    val localStart = (startOffset - cursor).coerceIn(0, len)
                    val localEnd = (endOffset - cursor).coerceIn(0, len)
                    if (localStart < localEnd) {
                        when (node) {
                            is WysiwygTextRun -> out.add(node.copy(text = node.text.substring(localStart, localEnd)))
                            is WysiwygInlineComponent -> if (localStart == 0 && localEnd >= len) {
                                out.add(node)
                            }
                        }
                    }
                }
                cursor = nodeEnd
                if (cursor >= endOffset) break
            }
            return normalizeRuns(out)
        }

        fun replaceRunsRange(
            runs: List<WysiwygInlineNode>,
            startOffset: Int,
            endOffset: Int,
            replacement: List<WysiwygInlineNode>
        ): List<WysiwygInlineNode> {
            val totalLen = runs.sumOf { it.plainTextLength }
            val safeStart = startOffset.coerceIn(0, totalLen)
            val safeEnd = endOffset.coerceIn(safeStart, totalLen)
            val before = extractRunsRange(runs, 0, safeStart)
            val after = extractRunsRange(runs, safeEnd, totalLen)
            return normalizeRuns(before + replacement + after)
        }

        fun normalizeRuns(runs: List<WysiwygInlineNode>): List<WysiwygInlineNode> {
            if (runs.isEmpty()) return emptyList()
            val out = mutableListOf<WysiwygInlineNode>()
            for (node in runs) {
                when (node) {
                    is WysiwygTextRun -> {
                        if (node.text.isEmpty()) continue
                        val prev = out.lastOrNull() as? WysiwygTextRun
                        if (prev != null && prev.style == node.style && prev.semanticClass == node.semanticClass) {
                            out[out.lastIndex] = prev.copy(text = prev.text + node.text)
                        } else {
                            out.add(node)
                        }
                    }
                    is WysiwygInlineComponent -> out.add(node)
                }
            }
            return out
        }

        private fun styleAtOffset(runs: List<WysiwygInlineNode>, offset: Int): WysiwygInlineStyle {
            var cursor = 0
            for (node in runs) {
                val next = cursor + node.plainTextLength
                if (offset <= next) {
                    return when (node) {
                        is WysiwygTextRun -> node.style
                        is WysiwygInlineComponent -> node.style
                    }
                }
                cursor = next
            }
            return WysiwygInlineStyle.DEFAULT
        }
    }
}
