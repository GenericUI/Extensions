package com.nexustools.genericui.ext.wysiwyg

/**
 * Pluggable programmatic decorator producing non-destructive [WysiwygDecorationSpan] overlays
 * from block index and plain text.
 */
fun interface WysiwygTextDecorator {
    fun decorate(blockIndex: Int, text: String): List<WysiwygDecorationSpan>
}
