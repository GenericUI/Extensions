package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Nested blockquote container block hosting child [WysiwygBlock] nodes.
 */
data class WysiwygBlockquoteBlock(
    override val id: String,
    val children: List<WysiwygBlock> = emptyList(),
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    override fun toPlainText(): String =
        children.joinToString(separator = "\n") { it.toPlainText() }
}
