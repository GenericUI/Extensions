package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Fenced or preformatted code block with optional language identifier and programmatic decorations.
 */
data class WysiwygCodeBlock(
    override val id: String,
    val language: String? = null,
    val text: String = "",
    val lineDecorations: List<WysiwygDecorationSpan> = emptyList(),
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    override fun toPlainText(): String = text

    override val textLength: Int
        get() = text.length
}
