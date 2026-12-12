package com.nexustools.genericui.ext.codeeditor

/**
 * Open descriptor defining lexical rules, comment delimiters, file extensions, markdown fence tags,
 * and keyword completion sets for a language in [SyntaxTokenizer] and [IdeCodeEditor].
 */
data class CodeLanguageDescriptor(
    val id: String,
    val displayName: String,
    val extensions: List<String> = emptyList(),
    val fenceTags: List<String> = emptyList(),
    val lineCommentPrefix: String? = "//",
    val blockCommentStart: String? = "/*",
    val blockCommentEnd: String? = "*/",
    val keywords: Set<String> = emptySet(),
    val isStylesheetLanguage: Boolean = false,
    val supportsXmlAttributes: Boolean = false
)
