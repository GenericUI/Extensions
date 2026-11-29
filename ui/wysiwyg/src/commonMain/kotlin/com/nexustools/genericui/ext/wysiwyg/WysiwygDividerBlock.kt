package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Horizontal divider rule (`---` / `<hr>`).
 */
data class WysiwygDividerBlock(
    override val id: String,
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    override fun toPlainText(): String = ""
}
