package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Heading block (`level` 1..6 corresponding to `<h1>`..`<h6>` and `#`..`######`).
 */
data class WysiwygHeadingBlock(
    override val id: String,
    val level: Int = 1,
    val runs: List<WysiwygInlineNode> = emptyList(),
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    val clampedLevel: Int
        get() = level.coerceIn(1, 6)

    override fun toPlainText(): String =
        if (runs.isEmpty()) "" else runs.joinToString(separator = "") { it.toPlainText() }

    override val textLength: Int
        get() = runs.sumOf { it.plainTextLength }
}
