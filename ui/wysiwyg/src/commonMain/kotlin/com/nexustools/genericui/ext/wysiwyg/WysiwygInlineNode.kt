package com.nexustools.genericui.ext.wysiwyg

/**
 * Sealed inline node inside a text-bearing [WysiwygBlock] (either a [WysiwygTextRun] or an
 * embedded [WysiwygInlineComponent]).
 */
sealed interface WysiwygInlineNode {
    /**
     * Character offset length occupied by this node in block-relative coordinates.
     * Embedded inline components occupy 1 atomic unit (`\uFFFC` by default).
     */
    val plainTextLength: Int

    /**
     * Plain-text representation of this inline node.
     */
    fun toPlainText(): String
}
