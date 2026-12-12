package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Text

/**
 * Collapsible accordion widget that displays an AI model's chain-of-thought / reasoning stream
 * with live streaming status, approximate token count, and expand/collapse toggle.
 */
class AiChatReasoningAccordion(
    reasoningText: String = "",
    isStreaming: Boolean = false,
    initiallyExpanded: Boolean = false,
    reasoningMode: String = ""
) : VStack() {

    var reasoningContent: String = reasoningText
        private set

    var isStreamingReasoning: Boolean = isStreaming
        private set

    var reasoningModeLabel: String = reasoningMode
        private set

    var isExpanded: Boolean = initiallyExpanded
        private set

    private val headerBar = HStack()
    private val headerText = Text()
    private val bodyContainer = Container("ai-reasoning-body")
    private val bodyText = Text(reasoningText)

    init {
        AiChatExtension.ensureStyleSheetRegistered()
        addClass("ai-reasoning-accordion")

        headerBar.addClass("ai-reasoning-header")
        headerBar.addChild(headerText)
        headerBar.setOnClick {
            toggleExpanded()
        }

        bodyContainer.addChild(bodyText)
        bodyContainer.isVisible = initiallyExpanded
        addChild(headerBar)
        addChild(bodyContainer)
        refreshView()
    }

    val headerTitle: String
        get() {
            val chevron = if (isExpanded) "▾" else "▸"
            val stateLabel = if (isStreamingReasoning) "Thinking..." else "Thought Process"
            val modeSuffix = reasoningModeLabel.trim()
                .takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
                ?.let { " [$it]" }
                .orEmpty()
            val approxTokens = (reasoningContent.length / 4).coerceAtLeast(if (reasoningContent.isNotEmpty()) 1 else 0)
            return "$chevron $stateLabel$modeSuffix ($approxTokens tokens)"
        }

    fun updateReasoning(
        content: String,
        streaming: Boolean = false,
        reasoningMode: String = reasoningModeLabel
    ) {
        reasoningContent = content
        isStreamingReasoning = streaming
        reasoningModeLabel = reasoningMode
        refreshView()
    }

    fun setExpandedState(expanded: Boolean) {
        isExpanded = expanded
        refreshView()
    }

    fun toggleExpanded() {
        setExpandedState(!isExpanded)
    }

    private fun refreshView() {
        headerText.text = headerTitle
        bodyText.text = reasoningContent
        bodyContainer.isVisible = isExpanded && reasoningContent.isNotBlank()
    }
}
