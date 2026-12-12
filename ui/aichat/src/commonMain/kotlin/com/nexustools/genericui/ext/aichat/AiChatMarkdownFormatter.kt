package com.nexustools.genericui.ext.aichat

/**
 * Markdown formatting and segment-splitting utilities for [AiChatMessageView], handling
 * `<think>` stripping, CRLF normalization, unclosed streaming fences, and fenced code extraction.
 */
object AiChatMarkdownFormatter {

    private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val OPEN_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
    private val MULTI_BLANK_LINE_REGEX = Regex("\\n{3,}")
    private val FENCE_REGEX = Regex("```([a-zA-Z0-9_+-]*)\\n([\\s\\S]*?)```")

    private val FENCE_START_REGEX = Regex("^```", RegexOption.MULTILINE)

    fun formatMarkdown(markdown: String): String {
        if (markdown.isEmpty()) return ""
        var cleaned = markdown
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(THINK_BLOCK_REGEX, "")
            .replace(OPEN_THINK_REGEX, "")
            .replace(MULTI_BLANK_LINE_REGEX, "\n\n")
            .trim()

        val fenceCount = FENCE_START_REGEX.findAll(cleaned).count()
        if (fenceCount % 2 != 0) {
            cleaned = "$cleaned\n```"
        }
        return cleaned
    }

    fun parseSegments(markdown: String): List<AiChatMarkdownSegment> {
        val formatted = formatMarkdown(markdown)
        if (formatted.isEmpty()) return emptyList()

        val segments = mutableListOf<AiChatMarkdownSegment>()
        var lastIndex = 0
        for (match in FENCE_REGEX.findAll(formatted)) {
            if (match.range.first > lastIndex) {
                val prose = formatted.substring(lastIndex, match.range.first).trim()
                if (prose.isNotEmpty()) {
                    segments.add(AiChatMarkdownSegment.Prose(prose))
                }
            }
            val lang = match.groupValues[1].trim()
            val code = match.groupValues[2].trimEnd()
            segments.add(AiChatMarkdownSegment.CodeBlock(languageTag = lang, code = code))
            lastIndex = match.range.last + 1
        }
        if (lastIndex < formatted.length) {
            val tail = formatted.substring(lastIndex).trim()
            if (tail.isNotEmpty()) {
                segments.add(AiChatMarkdownSegment.Prose(tail))
            }
        }
        return segments
    }
}
