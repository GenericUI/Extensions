package com.nexustools.genericui.ext.wysiwyg

/**
 * Editing policy governing how formatting and programmatic decorations operate in
 * [WysiwygField] and [WysiwygEditor].
 */
enum class WysiwygEditMode {
    /**
     * Styling is derived purely from text and [WysiwygTextDecorator] providers (e.g., code
     * syntax highlighting, Chromium Omnibox URL shading, regex/SQL tokenizers). User rich-text
     * formatting shortcuts (`Ctrl+B/I/U`) are disabled.
     */
    PROGRAMMATIC_STYLED,

    /**
     * Rich document mode where users toggle inline marks and block types via shortcuts,
     * [WysiwygToolbar], or [WysiwygCommandController], alongside optional programmatic decorators.
     */
    USER_STYLED,

    /**
     * Non-editable presentation mode preserving selection, copying, and inline/block components.
     */
    READ_ONLY
}
