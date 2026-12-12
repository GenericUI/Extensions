package com.nexustools.genericui.ext.aichat

/**
 * Conversation role for a rendered [AiChatTimelineEntry] inside [AiChatMessageView].
 */
enum class AiChatRole(
    val wireValue: String,
    val displayLabel: String
) {
    USER("user", "You"),
    ASSISTANT("assistant", "Assistant"),
    TOOL("tool", "Tool"),
    SYSTEM("system", "System");

    companion object {
        fun fromWireValue(value: String?): AiChatRole =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: ASSISTANT
    }
}
