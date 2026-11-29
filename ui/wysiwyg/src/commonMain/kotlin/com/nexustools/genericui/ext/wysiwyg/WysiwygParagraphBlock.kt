package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Standard paragraph (or single source line in [WysiwygEditMode.PROGRAMMATIC_STYLED]) block.
 */
data class WysiwygParagraphBlock(
    override val id: String,
    val runs: List<WysiwygInlineNode> = emptyList(),
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    override fun toPlainText(): String =
        if (runs.isEmpty()) "" else runs.joinToString(separator = "") { it.toPlainText() }

    override val textLength: Int
        get() = runs.sumOf { it.plainTextLength }
}
