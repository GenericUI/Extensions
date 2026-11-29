package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Sealed block-level node inside a [WysiwygDocument].
 */
sealed interface WysiwygBlock {
    val id: String
    val alignment: TextAlignment

    /**
     * Plain-text projection of this block used for coordinate indexing and text extraction.
     */
    fun toPlainText(): String

    /**
     * Total character offset length addressable within this block.
     */
    val textLength: Int
        get() = toPlainText().length
}
