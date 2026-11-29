package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.core.AbstractComponent

/**
 * Arbitrary GenericUI [AbstractComponent] (e.g., `@mention` badge, code fold `...` button, status
 * chip, inline action icon) embedded seamlessly inside a line's inline text flow.
 */
data class WysiwygInlineComponent(
    val slotKey: String,
    val component: AbstractComponent,
    val plainTextFallback: String = "\uFFFC",
    val metadata: Map<String, String> = emptyMap(),
    val style: WysiwygInlineStyle = WysiwygInlineStyle.DEFAULT
) : WysiwygInlineNode {
    override val plainTextLength: Int
        get() = normalizedFallback().length

    override fun toPlainText(): String = normalizedFallback()

    private fun normalizedFallback(): String = plainTextFallback.ifEmpty { "\uFFFC" }
}
