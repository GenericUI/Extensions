package com.nexustools.genericui.ext.aichat

import com.nexustools.knode.aitooling.providers.AiReasoningMode

/**
 * Quick-action starter prompt chip displayed in [AiChatContainer] for one-click prompt execution.
 */
data class AiQuickPromptChip(
    val label: String,
    val prompt: String,
    val tooltip: String? = null,
    val reasoningMode: AiReasoningMode? = null
)
