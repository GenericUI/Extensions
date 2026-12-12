package com.nexustools.genericui.ext.aichat

/**
 * Parsed segment produced by [AiChatMarkdownFormatter.parseSegments] separating prose markdown
 * from fenced code blocks.
 */
sealed interface AiChatMarkdownSegment {
    data class Prose(val markdown: String) : AiChatMarkdownSegment
    data class CodeBlock(val languageTag: String, val code: String) : AiChatMarkdownSegment
}
