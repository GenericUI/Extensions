package com.nexustools.genericui.ext.aichat

import com.nexustools.knode.aitooling.parser.extractLiveThinkingAndReply
import com.nexustools.knode.aitooling.parser.parsePartialJson
import com.nexustools.knode.aitooling.providers.AiChatMessage

/**
 * UI timeline model rendered by [AiChatMessageView], bridging wire [AiChatMessage] history items
 * and live streaming callbacks from `AiLiveChatSessionListener`.
 */
data class AiChatTimelineEntry(
    val id: String,
    val role: AiChatRole,
    val content: String = "",
    val rawContent: String = content,
    val reasoningText: String = "",
    val reasoningMode: String = "",
    val isReasoningStreaming: Boolean = false,
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
    val toolCalls: List<AiChatToolCallInfo> = emptyList(),
    val modelName: String? = null
) {
    val hasReasoning: Boolean
        get() = reasoningText.isNotBlank()

    val hasToolCalls: Boolean
        get() = toolCalls.isNotEmpty()

    companion object {
        fun fromMessage(
            message: AiChatMessage,
            id: String = "msg_${message.role}_${message.toolCallId ?: message.hashCode()}"
        ): AiChatTimelineEntry {
            val role = AiChatRole.fromWireValue(message.role)
            val raw = message.content.orEmpty()
            val split = if (role == AiChatRole.ASSISTANT && raw.isNotEmpty()) {
                extractLiveThinkingAndReply(rawAccumulatedContent = raw)
            } else {
                null
            }
            val visibleContent = split?.visibleReplyText ?: raw
            val reasoning = split?.thinkingText.orEmpty()
            val mappedTools = message.toolCalls.orEmpty().mapIndexed { index, tc ->
                val rawArgs = tc.function.arguments.ifBlank { "{}" }
                AiChatToolCallInfo(
                    id = tc.id.ifBlank { "${id}_tool_$index" },
                    name = tc.function.name,
                    rawArgs = rawArgs,
                    partialArgs = parsePartialJson(rawArgs),
                    status = AiToolCallStatus.COMPLETED
                )
            }
            val syntheticTool = if (role == AiChatRole.TOOL && mappedTools.isEmpty() && message.name != null) {
                listOf(
                    AiChatToolCallInfo(
                        id = message.toolCallId ?: id,
                        name = message.name!!,
                        rawArgs = "{}",
                        status = AiToolCallStatus.COMPLETED,
                        resultText = raw
                    )
                )
            } else {
                emptyList()
            }
            return AiChatTimelineEntry(
                id = id,
                role = role,
                content = if (syntheticTool.isNotEmpty()) "" else visibleContent,
                rawContent = raw,
                reasoningText = reasoning,
                isReasoningStreaming = split?.isThinkingOpen == true,
                toolCalls = mappedTools.ifEmpty { syntheticTool }
            )
        }
    }
}
