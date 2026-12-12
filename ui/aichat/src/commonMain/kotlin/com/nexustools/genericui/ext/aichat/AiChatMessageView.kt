package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.knode.aitooling.providers.AiChatMessage

/**
 * UI component rendering a single [AiChatTimelineEntry] (or [AiChatMessage]) bubble, including:
 * - Role & model header badge
 * - Collapsible [AiChatReasoningAccordion] for chain-of-thought reasoning blocks
 * - Markdown prose formatted via [AiChatMarkdownFormatter] and rendered with [MarkdownView]
 * - Fenced code blocks rendered via [AiChatCodeBlockRenderer]
 * - Live [AiChatToolCallCard] items with partial-JSON pills and `previewBase64` snapshots
 */
class AiChatMessageView(
    entry: AiChatTimelineEntry,
    var codeBlockRenderer: AiChatCodeBlockRenderer = AiChatExtension.codeBlockRenderer
) : VStack(gap = SpacingScale.S1) {

    constructor(
        message: AiChatMessage,
        codeBlockRenderer: AiChatCodeBlockRenderer = AiChatExtension.codeBlockRenderer
    ) : this(
        entry = AiChatTimelineEntry.fromMessage(message),
        codeBlockRenderer = codeBlockRenderer
    )

    var entry: AiChatTimelineEntry = entry
        private set

    private val headerBar = HStack(gap = SpacingScale.S2).apply {
        bootstrap.alignItems = AlignItems.CENTER
    }
    private val roleBadge = Badge(entry.role.displayLabel, type = BootstrapType.SECONDARY, pill = true)
    private val modelLabel = Text()

    val reasoningAccordion: AiChatReasoningAccordion = AiChatReasoningAccordion(
        reasoningText = entry.reasoningText,
        isStreaming = entry.isReasoningStreaming,
        reasoningMode = entry.reasoningMode
    )
    private val contentBlocksContainer = VStack(gap = SpacingScale.S1)
    private val toolCardsContainer = VStack(gap = SpacingScale.S1)

    private val toolCallCards = mutableListOf<AiChatToolCallCard>()
    private val renderedCodeBlocks = mutableListOf<AiChatRenderedCodeBlock>()
    private val renderedProseViews = mutableListOf<MarkdownView>()

    init {
        AiChatExtension.ensureStyleSheetRegistered()
        addClass("ai-chat-message-view")

        headerBar.addChild(roleBadge)
        headerBar.addChild(modelLabel)

        addChild(headerBar)
        addChild(reasoningAccordion)
        addChild(contentBlocksContainer)
        addChild(toolCardsContainer)

        bindEntry(entry)
    }

    fun getToolCallCards(): List<AiChatToolCallCard> = toolCallCards.toList()

    fun getRenderedCodeBlocks(): List<AiChatRenderedCodeBlock> = renderedCodeBlocks.toList()

    fun getRenderedProseViews(): List<MarkdownView> = renderedProseViews.toList()

    fun bindMessage(message: AiChatMessage) {
        bindEntry(AiChatTimelineEntry.fromMessage(message))
    }

    fun bindEntry(updated: AiChatTimelineEntry) {
        this.entry = updated

        removeClass("ai-message-role-user")
        removeClass("ai-message-role-assistant")
        removeClass("ai-message-role-tool")
        removeClass("ai-message-role-system")
        removeClass("ai-message-error")

        val roleClass = when (updated.role) {
            AiChatRole.USER -> "ai-message-role-user"
            AiChatRole.ASSISTANT -> "ai-message-role-assistant"
            AiChatRole.TOOL -> "ai-message-role-tool"
            AiChatRole.SYSTEM -> "ai-message-role-system"
        }
        addClass(roleClass)
        if (updated.isError) {
            addClass("ai-message-error")
        }

        roleBadge.text = updated.role.displayLabel
        roleBadge.bootstrap.type = when {
            updated.isError -> BootstrapType.DANGER
            updated.role == AiChatRole.USER -> BootstrapType.PRIMARY
            updated.role == AiChatRole.ASSISTANT -> BootstrapType.INFO
            updated.role == AiChatRole.TOOL -> BootstrapType.SUCCESS
            else -> BootstrapType.SECONDARY
        }

        val model = updated.modelName?.trim().orEmpty()
        modelLabel.text = model
        modelLabel.isVisible = model.isNotEmpty()

        if (updated.hasReasoning) {
            reasoningAccordion.isVisible = true
            reasoningAccordion.updateReasoning(
                content = updated.reasoningText,
                streaming = updated.isReasoningStreaming,
                reasoningMode = updated.reasoningMode
            )
        } else {
            reasoningAccordion.isVisible = false
        }

        rebuildContentBlocks(updated.content)
        rebuildToolCards(updated.toolCalls)
    }

    private fun rebuildContentBlocks(markdown: String) {
        contentBlocksContainer.clearChildren()
        renderedCodeBlocks.clear()
        renderedProseViews.clear()
        if (markdown.isBlank()) return

        val segments = AiChatMarkdownFormatter.parseSegments(markdown)
        for (segment in segments) {
            when (segment) {
                is AiChatMarkdownSegment.Prose -> {
                    val proseBlock = Container("ai-chat-markdown-prose")
                    val markdownView = MarkdownView(segment.markdown)
                    proseBlock.addChild(markdownView)
                    renderedProseViews.add(markdownView)
                    contentBlocksContainer.addChild(proseBlock)
                }
                is AiChatMarkdownSegment.CodeBlock -> {
                    val lineCount = segment.code.count { it == '\n' } + 1
                    val renderedCodeBlock = codeBlockRenderer.renderCodeBlock(
                        code = segment.code,
                        languageTag = segment.languageTag,
                        widthPx = 640,
                        heightPx = (lineCount * 22 + 24).coerceIn(80, 360)
                    )
                    renderedCodeBlocks.add(renderedCodeBlock)
                    contentBlocksContainer.addChild(renderedCodeBlock.component)
                }
            }
        }
    }

    private fun rebuildToolCards(calls: List<AiChatToolCallInfo>) {
        if (toolCallCards.size == calls.size) {
            var allSameIds = true
            for (i in calls.indices) {
                if (toolCallCards[i].currentToolCall.id != calls[i].id) {
                    allSameIds = false
                    break
                }
            }
            if (allSameIds) {
                for (i in calls.indices) {
                    toolCallCards[i].updateToolCall(calls[i])
                }
                return
            }
        }

        toolCardsContainer.clearChildren()
        toolCallCards.clear()
        for (tc in calls) {
            val card = AiChatToolCallCard(
                toolCall = tc,
                codeBlockRenderer = codeBlockRenderer
            )
            toolCallCards.add(card)
            toolCardsContainer.addChild(card)
        }
    }
}
