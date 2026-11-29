package com.nexustools.genericui.ext.wysiwyg

/**
 * Controls how focus changes affect decorated text presentation in [WysiwygField] and [WysiwygEditor].
 */
enum class WysiwygFocusStyleMode {
    /**
     * When unfocused, renders decorated spans in the Display Layer; on focus/click, hides the
     * Display Layer and reveals the native [com.nexustools.genericui.component.form.styled.StyledTextField]
     * for crisp full-bright editing, restoring the shaded Display Layer on blur or submit.
     */
    PLAIN_ON_FOCUS,

    /**
     * Keeps decorated spans visible continuously during editing.
     */
    LIVE_STYLED_OVERLAY
}
