package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.ext.wysiwyg.WysiwygDecorationSpan
import com.nexustools.genericui.ext.wysiwyg.WysiwygInlineStyle
import com.nexustools.genericui.ext.wysiwyg.WysiwygTextDecorator
import com.nexustools.genericui.ext.wysiwyg.WysiwygUnderlineStyle
import com.nexustools.genericui.style.color.RgbaColor

/**
 * [WysiwygTextDecorator] bridging [SyntaxTokenizer] tokens, [CodeEditorTheme] colors,
 * [CodeDiagnostic] squiggle/dotted/dashed underlines, bracket-match highlights, and search
 * match highlights into non-destructive [WysiwygDecorationSpan] overlays for [IdeCodeEditor].
 */
class CodeSyntaxWysiwygDecorator(
    var theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
    var tokenizer: SyntaxTokenizer = SyntaxTokenizer(),
    var lineMapper: (blockIndex: Int) -> Int = { it },
    var cachedTokensProvider: ((docLine: Int) -> List<SyntaxToken>?)? = null,
    var diagnosticsProvider: () -> List<CodeDiagnostic> = { emptyList() },
    var matchedBracketProvider: () -> CursorPosition? = { null },
    var caretPositionProvider: () -> CursorPosition? = { null },
    var searchHighlightsProvider: () -> List<TextRange> = { emptyList() }
) : WysiwygTextDecorator {

    override fun decorate(blockIndex: Int, text: String): List<WysiwygDecorationSpan> {
        val inlineMarkerIdx = text.indexOf('\uFFFC')
        val cleanLen = if (inlineMarkerIdx >= 0) inlineMarkerIdx else text.length
        if (cleanLen <= 0) return emptyList()
        val cleanText = if (cleanLen == text.length) text else text.substring(0, cleanLen)

        val docLine = lineMapper(blockIndex)
        val spans = mutableListOf<WysiwygDecorationSpan>()

        // 1. Syntax token highlights
        val cached = cachedTokensProvider?.invoke(docLine)
        val tokens = if (cached != null && tokensMatchLineLength(cached, cleanLen)) {
            cached
        } else {
            tokenizer.tokenizeLine(cleanText)
        }
        for (token in tokens) {
            if (token.type == SyntaxTokenType.WHITESPACE) continue
            val start = token.startColumn.coerceIn(0, cleanLen)
            val end = token.endColumn.coerceIn(start, cleanLen)
            if (start >= end) continue
            val isBold = token.type == SyntaxTokenType.KEYWORD
            val isItalic = token.type == SyntaxTokenType.COMMENT_LINE ||
                token.type == SyntaxTokenType.COMMENT_BLOCK ||
                token.type == SyntaxTokenType.DOC_COMMENT
            spans.add(
                WysiwygDecorationSpan(
                    startOffset = start,
                    endOffset = end,
                    style = WysiwygInlineStyle(
                        bold = isBold,
                        italic = isItalic,
                        foregroundColor = theme.colorForToken(token.type)
                    ),
                    cssClass = "code-token-${token.type.name.lowercase()}",
                    priority = 1
                )
            )
        }

        // 2. Find / search highlights
        for (range in searchHighlightsProvider()) {
            val rs = range.normalizedStart
            val re = range.normalizedEnd
            if (docLine !in rs.line..re.line) continue
            val start = (if (docLine == rs.line) rs.column else 0).coerceIn(0, cleanLen)
            val end = (if (docLine == re.line) re.column else cleanLen).coerceIn(start, cleanLen)
            if (start < end) {
                spans.add(
                    WysiwygDecorationSpan(
                        startOffset = start,
                        endOffset = end,
                        style = WysiwygInlineStyle(backgroundColor = SEARCH_MATCH_BACKGROUND),
                        cssClass = "code-search-match",
                        priority = 2
                    )
                )
            }
        }

        // 3. Matching bracket highlights (both matched partner and cursor bracket)
        val matched = matchedBracketProvider()
        if (matched != null) {
            if (matched.line == docLine && matched.column in 0 until cleanLen) {
                spans.add(bracketSpan(matched.column))
            }
            val caret = caretPositionProvider()
            if (caret != null && caret.line == docLine) {
                val caretCol = caret.column.coerceIn(0, cleanLen - 1)
                if ((caret.line != matched.line || caretCol != matched.column) &&
                    cleanText[caretCol] in BRACKET_CHARS
                ) {
                    spans.add(bracketSpan(caretCol))
                }
            }
        }

        // 4. Diagnostic squiggle/dotted/dashed underlines
        for (diag in diagnosticsProvider()) {
            val ds = diag.range.normalizedStart
            val de = diag.range.normalizedEnd
            if (docLine !in ds.line..de.line) continue
            var start = (if (docLine == ds.line) ds.column else 0).coerceIn(0, cleanLen)
            var end = (if (docLine == de.line) de.column else cleanLen).coerceIn(start, cleanLen)
            if (start == end) {
                if (start >= cleanLen) {
                    start = cleanLen - 1
                }
                end = (start + 1).coerceAtMost(cleanLen)
            }
            if (start < end) {
                val underline = when (diag.severity) {
                    CodeDiagnosticSeverity.ERROR,
                    CodeDiagnosticSeverity.WARNING -> WysiwygUnderlineStyle.WAVY
                    CodeDiagnosticSeverity.INFO -> WysiwygUnderlineStyle.DOTTED
                    CodeDiagnosticSeverity.HINT -> WysiwygUnderlineStyle.DASHED
                }
                spans.add(
                    WysiwygDecorationSpan(
                        startOffset = start,
                        endOffset = end,
                        style = WysiwygInlineStyle(
                            underlineDecoration = underline,
                            underlineColor = theme.colorForDiagnostic(diag.severity)
                        ),
                        cssClass = "code-diagnostic-${diag.severity.name.lowercase()}",
                        priority = 4,
                        tooltipText = "[${diag.severity.name}] ${diag.message}"
                    )
                )
            }
        }

        return spans
    }

    private fun bracketSpan(column: Int): WysiwygDecorationSpan =
        WysiwygDecorationSpan(
            startOffset = column,
            endOffset = column + 1,
            style = WysiwygInlineStyle(
                bold = true,
                backgroundColor = theme.selectionBackground,
                underlineDecoration = WysiwygUnderlineStyle.SOLID,
                underlineColor = theme.bracketMatchBorder
            ),
            cssClass = "code-bracket-match",
            priority = 3
        )

    private fun tokensMatchLineLength(tokens: List<SyntaxToken>, expectedLen: Int): Boolean {
        val lastEnd = tokens.lastOrNull()?.endColumn ?: 0
        return lastEnd == expectedLen
    }

    companion object {
        private val SEARCH_MATCH_BACKGROUND = RgbaColor(234, 179, 8, 90)
        private val BRACKET_CHARS = setOf('(', ')', '[', ']', '{', '}')
    }
}
