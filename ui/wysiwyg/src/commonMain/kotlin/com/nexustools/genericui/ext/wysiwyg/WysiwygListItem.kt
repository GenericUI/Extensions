package com.nexustools.genericui.ext.wysiwyg

/**
 * Single item within a [WysiwygListBlock], optionally carrying a task checkbox state.
 */
data class WysiwygListItem(
    val id: String,
    val runs: List<WysiwygInlineNode> = emptyList(),
    val checked: Boolean? = null,
    val indentLevel: Int = 0
) {
    fun toPlainText(): String =
        if (runs.isEmpty()) "" else runs.joinToString(separator = "") { it.toPlainText() }
}
