package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.core.AbstractComponent

/**
 * Rendered code-block widget returned by an [AiChatCodeBlockRenderer] together with an
 * in-place content updater used by tool-call inspectors and streaming views.
 */
class AiChatRenderedCodeBlock(
    val component: AbstractComponent,
    val updateCode: (code: String, languageTag: String) -> Unit
)
