package com.nexustools.genericui.ext.wysiwyg

/**
 * Directed selection range `[anchor .. focus]` inside a [WysiwygDocument], with normalized
 * [start] and [end] bounds.
 */
data class WysiwygSelection(
    val anchor: WysiwygDocPosition = WysiwygDocPosition.ZERO,
    val focus: WysiwygDocPosition = WysiwygDocPosition.ZERO
) {
    val isCollapsed: Boolean
        get() = anchor == focus

    val start: WysiwygDocPosition
        get() = if (anchor <= focus) anchor else focus

    val end: WysiwygDocPosition
        get() = if (anchor <= focus) focus else anchor

    companion object {
        val ZERO: WysiwygSelection = WysiwygSelection(WysiwygDocPosition.ZERO, WysiwygDocPosition.ZERO)

        fun collapsed(position: WysiwygDocPosition): WysiwygSelection =
            WysiwygSelection(anchor = position, focus = position)
    }
}
