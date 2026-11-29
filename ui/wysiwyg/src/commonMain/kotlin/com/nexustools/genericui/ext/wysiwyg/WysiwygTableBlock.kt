package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Structured rich table block with header and body rows of [WysiwygTableCell].
 */
data class WysiwygTableBlock(
    override val id: String,
    val headers: List<WysiwygTableCell> = emptyList(),
    val rows: List<List<WysiwygTableCell>> = emptyList(),
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    override fun toPlainText(): String {
        val allRows = buildList {
            if (headers.isNotEmpty()) add(headers)
            addAll(rows)
        }
        return allRows.joinToString(separator = "\n") { row ->
            row.joinToString(separator = "\t") { it.toPlainText() }
        }
    }
}
