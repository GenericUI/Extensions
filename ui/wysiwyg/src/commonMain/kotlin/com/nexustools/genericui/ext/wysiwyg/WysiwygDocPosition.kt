package com.nexustools.genericui.ext.wysiwyg

/**
 * Block-and-character-offset cursor coordinate inside a [WysiwygDocument].
 */
data class WysiwygDocPosition(
    val blockIndex: Int = 0,
    val offset: Int = 0
) : Comparable<WysiwygDocPosition> {
    override fun compareTo(other: WysiwygDocPosition): Int {
        val blockCmp = blockIndex.compareTo(other.blockIndex)
        return if (blockCmp != 0) blockCmp else offset.compareTo(other.offset)
    }

    companion object {
        val ZERO: WysiwygDocPosition = WysiwygDocPosition(0, 0)
    }
}
