package com.nexustools.genericui.ext.wysiwyg

/**
 * Styled contiguous plain-text run inside a [WysiwygBlock].
 */
data class WysiwygTextRun(
    val text: String,
    val style: WysiwygInlineStyle = WysiwygInlineStyle.DEFAULT,
    val semanticClass: String? = null
) : WysiwygInlineNode {
    override val plainTextLength: Int
        get() = text.length

    override fun toPlainText(): String = text
}
