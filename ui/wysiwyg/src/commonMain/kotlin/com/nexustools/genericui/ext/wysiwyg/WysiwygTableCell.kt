package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Rich cell inside a [WysiwygTableBlock] supporting inline styled runs and embedded components.
 */
data class WysiwygTableCell(
    val runs: List<WysiwygInlineNode> = emptyList(),
    val alignment: TextAlignment = TextAlignment.START
) {
    fun toPlainText(): String =
        if (runs.isEmpty()) "" else runs.joinToString(separator = "") { it.toPlainText() }
}
