package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.style.color.RgbaColor

/**
 * Immutable inline span styling attributes merged across base document runs and programmatic
 * [WysiwygDecorationSpan] overlays.
 */
data class WysiwygInlineStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val inlineCode: Boolean = false,
    val underlineDecoration: WysiwygUnderlineStyle = WysiwygUnderlineStyle.NONE,
    val underlineColor: RgbaColor? = null,
    val foregroundColor: RgbaColor? = null,
    val backgroundColor: RgbaColor? = null,
    val fontFamily: String? = null,
    val fontSizePx: Float? = null,
    val linkHref: String? = null,
    val cssClasses: Set<String> = emptySet()
) {
    /**
     * Returns `true` when any visual formatting or decoration attribute is set.
     */
    fun hasVisualMarks(): Boolean =
        bold || italic || underline || strikethrough || inlineCode ||
            underlineDecoration != WysiwygUnderlineStyle.NONE ||
            underlineColor != null || foregroundColor != null || backgroundColor != null ||
            fontFamily != null || fontSizePx != null || linkHref != null || cssClasses.isNotEmpty()

    /**
     * Overlays non-default attributes from [overlay] on top of this style.
     */
    fun mergeWith(overlay: WysiwygInlineStyle): WysiwygInlineStyle = WysiwygInlineStyle(
        bold = bold || overlay.bold,
        italic = italic || overlay.italic,
        underline = underline || overlay.underline,
        strikethrough = strikethrough || overlay.strikethrough,
        inlineCode = inlineCode || overlay.inlineCode,
        underlineDecoration = if (overlay.underlineDecoration != WysiwygUnderlineStyle.NONE) {
            overlay.underlineDecoration
        } else {
            underlineDecoration
        },
        underlineColor = overlay.underlineColor ?: underlineColor,
        foregroundColor = overlay.foregroundColor ?: foregroundColor,
        backgroundColor = overlay.backgroundColor ?: backgroundColor,
        fontFamily = overlay.fontFamily ?: fontFamily,
        fontSizePx = overlay.fontSizePx ?: fontSizePx,
        linkHref = overlay.linkHref ?: linkHref,
        cssClasses = if (overlay.cssClasses.isEmpty()) cssClasses else cssClasses + overlay.cssClasses
    )

    companion object {
        val DEFAULT: WysiwygInlineStyle = WysiwygInlineStyle()
    }
}
