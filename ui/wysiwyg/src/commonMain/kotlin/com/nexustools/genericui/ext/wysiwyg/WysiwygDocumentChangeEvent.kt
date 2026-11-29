package com.nexustools.genericui.ext.wysiwyg

/**
 * Event payload emitted when a [WysiwygDocument]'s block tree or plain text mutates.
 */
data class WysiwygDocumentChangeEvent(
    val affectedBlockRange: IntRange,
    val previousBlockCount: Int,
    val newBlockCount: Int,
    val selection: WysiwygSelection,
    val transaction: WysiwygTransaction? = null
)
