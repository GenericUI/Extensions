package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Executes editing and rich-text formatting commands against a [WysiwygDocument] while enforcing
 * [WysiwygEditMode] rules (`USER_STYLED` vs `PROGRAMMATIC_STYLED` vs `READ_ONLY`).
 */
class WysiwygCommandController(
    val document: WysiwygDocument,
    var editMode: WysiwygEditMode = WysiwygEditMode.USER_STYLED
) {
    val canEditText: Boolean
        get() = editMode != WysiwygEditMode.READ_ONLY

    val canFormatRichText: Boolean
        get() = editMode == WysiwygEditMode.USER_STYLED

    val canUndo: Boolean
        get() = canEditText && document.history.canUndo

    val canRedo: Boolean
        get() = canEditText && document.history.canRedo

    fun insertText(text: String, coalesceKey: String? = null): Boolean {
        if (!canEditText) return false
        document.applyTransaction(
            WysiwygTransaction.ReplaceRange(document.selection, text),
            recordUndo = true,
            coalesceKey = coalesceKey
        )
        return true
    }

    fun insertNewline(): Boolean = insertText("\n")

    fun deleteBackward(): Boolean {
        if (!canEditText) return false
        val sel = document.selection
        if (!sel.isCollapsed) {
            document.applyTransaction(WysiwygTransaction.DeleteRange(sel))
            return true
        }
        val pos = sel.start
        if (pos.offset > 0) {
            val range = WysiwygSelection(
                WysiwygDocPosition(pos.blockIndex, pos.offset - 1),
                pos
            )
            document.applyTransaction(WysiwygTransaction.DeleteRange(range), coalesceKey = "delete-back")
            return true
        }
        if (pos.blockIndex > 0) {
            val prevBlockLen = document.getBlock(pos.blockIndex - 1)?.textLength ?: 0
            val range = WysiwygSelection(
                WysiwygDocPosition(pos.blockIndex - 1, prevBlockLen),
                pos
            )
            document.applyTransaction(WysiwygTransaction.DeleteRange(range))
            return true
        }
        return false
    }

    fun deleteForward(): Boolean {
        if (!canEditText) return false
        val sel = document.selection
        if (!sel.isCollapsed) {
            document.applyTransaction(WysiwygTransaction.DeleteRange(sel))
            return true
        }
        val pos = sel.start
        val blockLen = document.getBlock(pos.blockIndex)?.textLength ?: 0
        if (pos.offset < blockLen) {
            val range = WysiwygSelection(
                pos,
                WysiwygDocPosition(pos.blockIndex, pos.offset + 1)
            )
            document.applyTransaction(WysiwygTransaction.DeleteRange(range), coalesceKey = "delete-fwd")
            return true
        }
        if (pos.blockIndex < document.blockCount - 1) {
            val range = WysiwygSelection(
                pos,
                WysiwygDocPosition(pos.blockIndex + 1, 0)
            )
            document.applyTransaction(WysiwygTransaction.DeleteRange(range))
            return true
        }
        return false
    }

    fun undo(): Boolean = canEditText && document.undo()

    fun redo(): Boolean = canEditText && document.redo()

    fun selectAll() {
        document.selectAll()
    }

    fun getSelectedText(): String = document.getSelectedText()

    fun toggleBold(): Boolean = toggleInlineMark(
        hasMark = { it.bold },
        applyStyle = { style, all -> style.copy(bold = !all) }
    )

    fun toggleItalic(): Boolean = toggleInlineMark(
        hasMark = { it.italic },
        applyStyle = { style, all -> style.copy(italic = !all) }
    )

    fun toggleUnderline(): Boolean = toggleInlineMark(
        hasMark = { it.underline || it.underlineDecoration == WysiwygUnderlineStyle.SOLID },
        applyStyle = { style, all ->
            val next = !all
            style.copy(
                underline = next,
                underlineDecoration = if (next) WysiwygUnderlineStyle.SOLID else WysiwygUnderlineStyle.NONE
            )
        }
    )

    fun toggleStrikethrough(): Boolean = toggleInlineMark(
        hasMark = { it.strikethrough },
        applyStyle = { style, all -> style.copy(strikethrough = !all) }
    )

    fun toggleInlineCode(): Boolean = toggleInlineMark(
        hasMark = { it.inlineCode },
        applyStyle = { style, all -> style.copy(inlineCode = !all) }
    )

    fun setLink(href: String?): Boolean = toggleInlineMark(
        hasMark = { it.linkHref == href && href != null },
        applyStyle = { style, _ ->
            style.copy(
                linkHref = href?.trim()?.takeIf { it.isNotEmpty() },
                underline = !href.isNullOrBlank() || style.underline,
                underlineDecoration = if (!href.isNullOrBlank()) WysiwygUnderlineStyle.SOLID else style.underlineDecoration
            )
        }
    )

    fun setTextColor(color: RgbaColor?): Boolean = toggleInlineMark(
        hasMark = { it.foregroundColor == color },
        applyStyle = { style, _ -> style.copy(foregroundColor = color) }
    )

    fun setBackgroundColor(color: RgbaColor?): Boolean = toggleInlineMark(
        hasMark = { it.backgroundColor == color },
        applyStyle = { style, _ -> style.copy(backgroundColor = color) }
    )

    fun clearFormatting(): Boolean = toggleInlineMark(
        hasMark = { false },
        applyStyle = { _, _ -> WysiwygInlineStyle.DEFAULT }
    )

    fun setParagraph(): Boolean {
        if (!canFormatRichText) return false
        val idx = document.selection.start.blockIndex
        document.applyTransaction(
            WysiwygTransaction.SetBlockType(idx) { existing ->
                WysiwygParagraphBlock(
                    id = existing.id,
                    runs = WysiwygDocument.runsForBlock(existing),
                    alignment = existing.alignment
                )
            }
        )
        return true
    }

    fun setHeading(level: Int): Boolean {
        if (!canFormatRichText) return false
        val idx = document.selection.start.blockIndex
        val clamped = level.coerceIn(1, 6)
        document.applyTransaction(
            WysiwygTransaction.SetBlockType(idx) { existing ->
                WysiwygHeadingBlock(
                    id = existing.id,
                    level = clamped,
                    runs = WysiwygDocument.runsForBlock(existing),
                    alignment = existing.alignment
                )
            }
        )
        return true
    }

    fun toggleBlockquote(): Boolean {
        if (!canFormatRichText) return false
        val idx = document.selection.start.blockIndex
        document.applyTransaction(
            WysiwygTransaction.SetBlockType(idx) { existing ->
                if (existing is WysiwygBlockquoteBlock) {
                    existing.children.firstOrNull() ?: WysiwygParagraphBlock(id = existing.id, alignment = existing.alignment)
                } else {
                    val inner = WysiwygParagraphBlock(
                        id = "${existing.id}-q0",
                        runs = WysiwygDocument.runsForBlock(existing),
                        alignment = existing.alignment
                    )
                    WysiwygBlockquoteBlock(id = existing.id, children = listOf(inner), alignment = existing.alignment)
                }
            }
        )
        return true
    }

    fun toggleList(kind: WysiwygListKind): Boolean {
        if (!canFormatRichText) return false
        val idx = document.selection.start.blockIndex
        document.applyTransaction(
            WysiwygTransaction.SetBlockType(idx) { existing ->
                if (existing is WysiwygListBlock && existing.kind == kind) {
                    WysiwygParagraphBlock(
                        id = existing.id,
                        runs = WysiwygDocument.runsForBlock(existing),
                        alignment = existing.alignment
                    )
                } else {
                    val itemChecked = if (kind == WysiwygListKind.TASK) false else null
                    val items = if (existing is WysiwygListBlock) {
                        existing.items.map { it.copy(checked = if (kind == WysiwygListKind.TASK) (it.checked ?: false) else null) }
                    } else {
                        listOf(
                            WysiwygListItem(
                                id = "${existing.id}-item-0",
                                runs = WysiwygDocument.runsForBlock(existing),
                                checked = itemChecked
                            )
                        )
                    }
                    WysiwygListBlock(id = existing.id, kind = kind, items = items, alignment = existing.alignment)
                }
            }
        )
        return true
    }

    fun toggleBulletList(): Boolean = toggleList(WysiwygListKind.BULLET)

    fun toggleOrderedList(): Boolean = toggleList(WysiwygListKind.ORDERED)

    fun toggleTaskList(): Boolean = toggleList(WysiwygListKind.TASK)

    fun toggleCodeBlock(language: String? = null): Boolean {
        if (!canFormatRichText) return false
        val idx = document.selection.start.blockIndex
        document.applyTransaction(
            WysiwygTransaction.SetBlockType(idx) { existing ->
                if (existing is WysiwygCodeBlock) {
                    WysiwygParagraphBlock(
                        id = existing.id,
                        runs = if (existing.text.isEmpty()) emptyList() else listOf(WysiwygTextRun(existing.text)),
                        alignment = existing.alignment
                    )
                } else {
                    WysiwygCodeBlock(
                        id = existing.id,
                        language = language,
                        text = existing.toPlainText(),
                        alignment = existing.alignment
                    )
                }
            }
        )
        return true
    }

    fun setAlignment(alignment: TextAlignment): Boolean {
        if (!canFormatRichText) return false
        document.applyTransaction(
            WysiwygTransaction.SetBlockAlignment(document.selection.start.blockIndex, alignment)
        )
        return true
    }

    fun insertDivider(): Boolean {
        if (!canFormatRichText) return false
        val insertIdx = (document.selection.start.blockIndex + 1).coerceIn(0, document.blockCount)
        document.applyTransaction(
            WysiwygTransaction.InsertBlockComponent(
                blockIndex = insertIdx,
                block = WysiwygDividerBlock(id = "divider-$insertIdx")
            )
        )
        return true
    }

    fun insertTable(columns: Int = 2, rows: Int = 2): Boolean {
        if (!canFormatRichText) return false
        val cols = columns.coerceIn(1, 16)
        val bodyRows = rows.coerceIn(1, 64)
        val insertIdx = (document.selection.start.blockIndex + 1).coerceIn(0, document.blockCount)
        val headers = (1..cols).map { c -> WysiwygTableCell(listOf(WysiwygTextRun("Header $c"))) }
        val tableRows = (1..bodyRows).map {
            (1..cols).map { WysiwygTableCell(listOf(WysiwygTextRun(""))) }
        }
        document.applyTransaction(
            WysiwygTransaction.InsertBlockComponent(
                blockIndex = insertIdx,
                block = WysiwygTableBlock(id = "table-$insertIdx", headers = headers, rows = tableRows)
            )
        )
        return true
    }

    fun insertInlineComponent(component: WysiwygInlineComponent): Boolean {
        if (!canFormatRichText) return false
        document.applyTransaction(
            WysiwygTransaction.InsertInlineComponent(document.selection.start, component)
        )
        return true
    }

    fun insertBlockComponent(componentBlock: WysiwygEmbeddedComponentBlock): Boolean {
        if (!canFormatRichText) return false
        val insertIdx = (document.selection.start.blockIndex + 1).coerceIn(0, document.blockCount)
        document.applyTransaction(
            WysiwygTransaction.InsertBlockComponent(insertIdx, componentBlock)
        )
        return true
    }

    fun activeInlineStyle(): WysiwygInlineStyle {
        val pos = document.selection.start
        val block = document.getBlock(pos.blockIndex) ?: return WysiwygInlineStyle.DEFAULT
        val runs = WysiwygDocument.runsForBlock(block)
        var cursor = 0
        for (node in runs) {
            val end = cursor + node.plainTextLength
            if (pos.offset <= end) {
                return when (node) {
                    is WysiwygTextRun -> node.style
                    is WysiwygInlineComponent -> node.style
                }
            }
            cursor = end
        }
        return WysiwygInlineStyle.DEFAULT
    }

    fun activeBlock(): WysiwygBlock? = document.getBlock(document.selection.start.blockIndex)

    private fun toggleInlineMark(
        hasMark: (WysiwygInlineStyle) -> Boolean,
        applyStyle: (WysiwygInlineStyle, Boolean) -> WysiwygInlineStyle
    ): Boolean {
        if (!canFormatRichText) return false
        val sel = document.selection
        if (sel.isCollapsed) return false
        document.applyTransaction(
            WysiwygTransaction.ToggleMark(
                range = sel,
                applyStyle = applyStyle,
                hasMark = hasMark
            )
        )
        return true
    }
}
