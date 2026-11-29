package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Atomic, undoable edit operation applied to a [WysiwygDocument].
 */
sealed interface WysiwygTransaction {

    data class InsertText(
        val position: WysiwygDocPosition,
        val text: String
    ) : WysiwygTransaction

    data class DeleteRange(
        val range: WysiwygSelection
    ) : WysiwygTransaction

    data class ReplaceRange(
        val range: WysiwygSelection,
        val text: String
    ) : WysiwygTransaction

    data class ToggleMark(
        val range: WysiwygSelection,
        val applyStyle: (WysiwygInlineStyle, allHaveMark: Boolean) -> WysiwygInlineStyle,
        val hasMark: (WysiwygInlineStyle) -> Boolean
    ) : WysiwygTransaction

    data class SetBlockType(
        val blockIndex: Int,
        val targetBlock: (existing: WysiwygBlock) -> WysiwygBlock
    ) : WysiwygTransaction

    data class SetBlockAlignment(
        val blockIndex: Int,
        val alignment: TextAlignment
    ) : WysiwygTransaction

    data class InsertInlineComponent(
        val position: WysiwygDocPosition,
        val component: WysiwygInlineComponent
    ) : WysiwygTransaction

    data class InsertBlockComponent(
        val blockIndex: Int,
        val block: WysiwygBlock
    ) : WysiwygTransaction

    data class ReplaceBlocks(
        val blocks: List<WysiwygBlock>,
        val selection: WysiwygSelection = WysiwygSelection.ZERO
    ) : WysiwygTransaction
}
