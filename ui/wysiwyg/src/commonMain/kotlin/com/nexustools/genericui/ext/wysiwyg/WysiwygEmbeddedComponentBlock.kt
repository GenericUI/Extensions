package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.bootstrap.TextAlignment

/**
 * Block-level embedded GenericUI [AbstractComponent] (cards, charts, media players, custom forms)
 * mounted directly inside the [WysiwygDocument] block flow.
 */
data class WysiwygEmbeddedComponentBlock(
    override val id: String,
    val slotKey: String,
    val component: AbstractComponent,
    val metadata: Map<String, String> = emptyMap(),
    override val alignment: TextAlignment = TextAlignment.START
) : WysiwygBlock {
    override fun toPlainText(): String = ""
}
