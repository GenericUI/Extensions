package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Bullet, ordered, or task list block containing one or more [WysiwygListItem] entries.
 */
data class WysiwygListBlock(
    override val id: String,
    val kind: WysiwygListKind = WysiwygListKind.BULLET,
    val items: List<WysiwygListItem> = emptyList(),
    val startNumber: Int = 1,
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    override fun toPlainText(): String =
        items.joinToString(separator = "\n") { it.toPlainText() }
}
