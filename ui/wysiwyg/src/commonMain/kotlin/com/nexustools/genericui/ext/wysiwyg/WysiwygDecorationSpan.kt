package com.nexustools.genericui.ext.wysiwyg

/**
 * Non-destructive programmatic decoration span produced by a [WysiwygTextDecorator]
 * (syntax tokens, URL scheme/host/path shading, diagnostics, bracket highlights, search matches,
 * or inline fold replacements).
 */
data class WysiwygDecorationSpan(
    val startOffset: Int,
    val endOffset: Int,
    val style: WysiwygInlineStyle = WysiwygInlineStyle.DEFAULT,
    val cssClass: String? = null,
    val priority: Int = 0,
    val inlineComponent: WysiwygInlineComponent? = null,
    val tooltipText: String? = null
)
