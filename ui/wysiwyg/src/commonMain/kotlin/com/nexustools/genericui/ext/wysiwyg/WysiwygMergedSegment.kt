package com.nexustools.genericui.ext.wysiwyg

/**
 * Output segment emitted by [WysiwygSpanMerger] after splitting base runs, programmatic
 * [WysiwygDecorationSpan] overlays, selection highlights, and caret markers at exact offsets.
 */
sealed interface WysiwygMergedSegment {

    data class TextSegment(
        val text: String,
        val style: WysiwygInlineStyle,
        val startOffset: Int,
        val endOffset: Int,
        val isSelected: Boolean = false,
        val cssClasses: Set<String> = emptySet(),
        val tooltipText: String? = null
    ) : WysiwygMergedSegment

    data class ComponentSegment(
        val component: WysiwygInlineComponent,
        val startOffset: Int,
        val endOffset: Int,
        val isSelected: Boolean = false
    ) : WysiwygMergedSegment

    data class CaretSegment(
        val offset: Int
    ) : WysiwygMergedSegment
}
