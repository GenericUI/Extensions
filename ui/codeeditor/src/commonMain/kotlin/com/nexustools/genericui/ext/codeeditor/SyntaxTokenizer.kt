package com.nexustools.genericui.ext.codeeditor

import com.nexustools.knode.ast.lex.TokenBuffer
import com.nexustools.knode.ast.model.AstLineLexState
import com.nexustools.knode.ast.model.AstTokenCategory
import com.nexustools.knode.ast.registry.AstLanguagePlugin
import com.nexustools.knode.ast.source.SourceDocument
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Multi-language syntax tokenizer that delegates to registered `knode:extensions:ast`
 * [AstLanguagePlugin] implementations via [AstLanguageRegistry], with stateful line-level
 * fallback when a language has no registered AST plugin.
 */
class SyntaxTokenizer(
    language: CodeLanguage = CodeLanguage.KOTLIN
) {
    private val logger = NullLogger("codeeditor", "tokenizer")

    var languageDescriptor: CodeLanguageDescriptor = CodeLanguageRegistry.forLanguage(language)

    var language: CodeLanguage
        get() = CodeLanguage.fromIdOrNull(languageDescriptor.id) ?: CodeLanguage.PLAIN_TEXT
        set(value) {
            languageDescriptor = CodeLanguageRegistry.forLanguage(value)
        }

    constructor(languageDescriptor: CodeLanguageDescriptor) : this(
        CodeLanguage.fromIdOrNull(languageDescriptor.id) ?: CodeLanguage.PLAIN_TEXT
    ) {
        this.languageDescriptor = languageDescriptor
    }

    /**
     * Returns the active `knode:extensions:ast` plugin for [languageDescriptor], or `null`
     * when no plugin is currently registered.
     */
    fun activeAstPlugin(): AstLanguagePlugin? =
        AstTokenMapper.resolvePlugin(languageDescriptor)

    fun tokenizeDocument(lines: List<String>): List<List<SyntaxToken>> {
        if (lines.isEmpty()) return emptyList()
        val plugin = AstTokenMapper.resolvePlugin(languageDescriptor)
        if (plugin != null) {
            return tokenizeDocumentWithAst(plugin, lines)
        }
        return tokenizeDocumentFallback(lines)
    }

    fun tokenizeLine(line: String, inBlockCommentStart: Boolean = false): List<SyntaxToken> {
        val plugin = AstTokenMapper.resolvePlugin(languageDescriptor)
        if (plugin != null && !inBlockCommentStart) {
            val doc = SourceDocument("buffer", line)
            val result = plugin.tokenizeLineRange(doc, 0, 0, initialState = null)
            return mapLineBuffer(doc, result.tokens, line, 0)
        }
        val tokens = ArrayList<SyntaxToken>()
        tokenizeLineStateful(line, inBlockCommentStart, false, tokens)
        return tokens
    }

    fun tokenizeLineRangeWithState(
        line: String,
        lineIndex: Int,
        initialState: AstLineLexState?
    ): Pair<List<SyntaxToken>, AstLineLexState?> {
        val plugin = AstTokenMapper.resolvePlugin(languageDescriptor)
        if (plugin != null) {
            val doc = SourceDocument("buffer", line)
            val result = plugin.tokenizeLineRange(doc, 0, 0, initialState)
            return mapLineBuffer(doc, result.tokens, line, 0) to result.endState
        }
        val tokens = ArrayList<SyntaxToken>()
        tokenizeLineStateful(line, false, false, tokens)
        return tokens to null
    }

    private fun tokenizeDocumentWithAst(
        plugin: AstLanguagePlugin,
        lines: List<String>
    ): List<List<SyntaxToken>> {
        val text = lines.joinToString("\n")
        val doc = SourceDocument("buffer", text)
        val buffer = plugin.tokenize(doc)
        val packed = AstTokenMapper.hasPackedCategoryOrdinals(buffer)
        val result = ArrayList<MutableList<SyntaxToken>>(lines.size)
        for (i in lines.indices) {
            result.add(mutableListOf())
        }
        val cursors = IntArray(lines.size)
        val lineStarts = IntArray(lines.size)
        var offset = 0
        for (i in lines.indices) {
            lineStarts[i] = offset
            offset += lines[i].length + 1
        }

        val count = buffer.size
        for (i in 0 until count) {
            val rawStart = buffer.startAt(i).coerceIn(0, text.length)
            val rawEnd = buffer.endAt(i).coerceIn(rawStart, text.length)
            if (rawStart >= rawEnd) continue

            val category = if (packed) {
                AstTokenMapper.decodePackedCategory(buffer.flagsAt(i))
            } else {
                null
            }
            if (category == AstTokenCategory.EOF) continue

            val startPos = doc.positionAt(rawStart)
            val endPos = doc.positionAt(rawEnd)
            val startLine = (startPos.line - 1).coerceIn(0, lines.lastIndex)
            val endLine = (endPos.line - 1).coerceIn(startLine, lines.lastIndex)

            for (lineIdx in startLine..endLine) {
                val lineText = lines[lineIdx]
                val colStart = (if (lineIdx == startLine) rawStart - lineStarts[lineIdx] else 0)
                    .coerceIn(0, lineText.length)
                val colEnd = (if (lineIdx == endLine) rawEnd - lineStarts[lineIdx] else lineText.length)
                    .coerceIn(colStart, lineText.length)
                if (colStart >= colEnd) continue

                val out = result[lineIdx]
                val cur = cursors[lineIdx]
                if (colStart > cur) {
                    val gapText = lineText.substring(cur, colStart)
                    val gapType = if (gapText.all { it.isWhitespace() }) {
                        SyntaxTokenType.WHITESPACE
                    } else {
                        SyntaxTokenType.PLAIN
                    }
                    out.add(SyntaxToken(gapType, cur, colStart, gapText))
                }
                val segStart = colStart.coerceAtLeast(cur)
                if (segStart < colEnd) {
                    val slice = lineText.substring(segStart, colEnd)
                    val tokenType = if (category != null) {
                        refineAstTokenType(category, slice, lineText, segStart, colEnd)
                    } else {
                        classifySpanWithDescriptor(slice, lineText, segStart)
                    }
                    out.add(SyntaxToken(tokenType, segStart, colEnd, slice))
                    cursors[lineIdx] = colEnd
                }
            }
        }

        for (lineIdx in lines.indices) {
            val lineText = lines[lineIdx]
            val cur = cursors[lineIdx]
            if (cur < lineText.length) {
                val tail = lineText.substring(cur)
                val tailType = if (tail.all { it.isWhitespace() }) {
                    SyntaxTokenType.WHITESPACE
                } else {
                    SyntaxTokenType.PLAIN
                }
                result[lineIdx].add(SyntaxToken(tailType, cur, lineText.length, tail))
            }
        }
        logger.debug("Tokenized document via AST plugin", plugin.id, "lines=", lines.size)
        return result
    }

    private fun mapLineBuffer(
        doc: SourceDocument,
        buffer: TokenBuffer,
        line: String,
        lineStartOffset: Int
    ): List<SyntaxToken> {
        if (line.isEmpty()) return emptyList()
        val packed = AstTokenMapper.hasPackedCategoryOrdinals(buffer)
        val out = ArrayList<SyntaxToken>(buffer.size + 4)
        var cursor = 0
        for (i in 0 until buffer.size) {
            val rawStart = (buffer.startAt(i) - lineStartOffset).coerceIn(0, line.length)
            val rawEnd = (buffer.endAt(i) - lineStartOffset).coerceIn(rawStart, line.length)
            if (rawStart >= rawEnd) continue
            val category = if (packed) AstTokenMapper.decodePackedCategory(buffer.flagsAt(i)) else null
            if (category == AstTokenCategory.EOF) continue
            if (rawStart > cursor) {
                val gap = line.substring(cursor, rawStart)
                val gapType = if (gap.all { it.isWhitespace() }) SyntaxTokenType.WHITESPACE else SyntaxTokenType.PLAIN
                out.add(SyntaxToken(gapType, cursor, rawStart, gap))
            }
            val segStart = rawStart.coerceAtLeast(cursor)
            if (segStart < rawEnd) {
                val slice = line.substring(segStart, rawEnd)
                val tokenType = if (category != null) {
                    refineAstTokenType(category, slice, line, segStart, rawEnd)
                } else {
                    classifySpanWithDescriptor(slice, line, segStart)
                }
                out.add(SyntaxToken(tokenType, segStart, rawEnd, slice))
                cursor = rawEnd
            }
        }
        if (cursor < line.length) {
            val tail = line.substring(cursor)
            val tailType = if (tail.all { it.isWhitespace() }) SyntaxTokenType.WHITESPACE else SyntaxTokenType.PLAIN
            out.add(SyntaxToken(tailType, cursor, line.length, tail))
        }
        return out
    }

    private fun refineAstTokenType(
        category: AstTokenCategory,
        slice: String,
        line: String,
        start: Int,
        end: Int
    ): SyntaxTokenType = when (category) {
        AstTokenCategory.COMMENT -> if (slice.startsWith("/*")) SyntaxTokenType.COMMENT_BLOCK else SyntaxTokenType.COMMENT_LINE
        AstTokenCategory.IDENTIFIER -> {
            val nextNonSpace = line.substring(end).firstOrNull { !it.isWhitespace() }
            when {
                slice == "true" || slice == "false" || slice == "null" || slice == "None" || slice == "nil" ->
                    SyntaxTokenType.BOOLEAN_LITERAL
                nextNonSpace == '(' -> SyntaxTokenType.FUNCTION_NAME
                slice.isNotEmpty() && slice[0].isUpperCase() -> SyntaxTokenType.TYPE_IDENTIFIER
                start > 0 && line[start - 1] == '.' -> SyntaxTokenType.PROPERTY
                else -> SyntaxTokenType.VARIABLE
            }
        }
        AstTokenCategory.KEYWORD,
        AstTokenCategory.SOFT_KEYWORD,
        AstTokenCategory.CONTROL_KEYWORD -> {
            if (slice == "true" || slice == "false" || slice == "null" || slice == "None" || slice == "nil") {
                SyntaxTokenType.BOOLEAN_LITERAL
            } else {
                SyntaxTokenType.KEYWORD
            }
        }
        else -> AstTokenMapper.mapAstCategory(category)
    }

    private fun classifySpanWithDescriptor(slice: String, line: String, start: Int): SyntaxTokenType {
        if (slice.all { it.isWhitespace() }) return SyntaxTokenType.WHITESPACE
        val descriptor = languageDescriptor
        val lineComment = descriptor.lineCommentPrefix
        val blockStart = descriptor.blockCommentStart
        if (slice.startsWith("/**") || slice.startsWith("///")) return SyntaxTokenType.DOC_COMMENT
        if (lineComment != null && slice.startsWith(lineComment)) return SyntaxTokenType.COMMENT_LINE
        if (blockStart != null && slice.startsWith(blockStart)) return SyntaxTokenType.COMMENT_BLOCK
        if (slice.startsWith("\"") || slice.startsWith("'") || slice.startsWith("`")) return SyntaxTokenType.STRING_LITERAL
        if (slice.startsWith("@")) return SyntaxTokenType.ANNOTATION
        val ch = slice[0]
        if (ch.isDigit() || (ch == '#' && descriptor.isStylesheetLanguage && isHexColor(slice))) {
            return SyntaxTokenType.NUMBER_LITERAL
        }
        if (ch == '#' && descriptor.isStylesheetLanguage) return SyntaxTokenType.TAG_NAME
        if (ch in "{}()[].,;:") return SyntaxTokenType.PUNCTUATION
        if (ch.isLetter() || ch == '_' || ch == '$') {
            val end = (start + slice.length).coerceAtMost(line.length)
            val nextNonSpace = line.substring(end).firstOrNull { !it.isWhitespace() }
            if (descriptor.isStylesheetLanguage) {
                val lower = slice.lowercase()
                return when {
                    slice.startsWith("$") -> SyntaxTokenType.VARIABLE
                    lower == "true" || lower == "false" || lower == "null" -> SyntaxTokenType.BOOLEAN_LITERAL
                    nextNonSpace == '(' -> SyntaxTokenType.FUNCTION_NAME
                    lower in SCSS_PROPERTY_SET && nextNonSpace == ':' -> SyntaxTokenType.PROPERTY
                    start > 0 && line[start - 1] == '.' -> SyntaxTokenType.PROPERTY
                    lower in SCSS_TAG_SET -> SyntaxTokenType.TAG_NAME
                    lower in descriptor.keywords -> SyntaxTokenType.KEYWORD
                    nextNonSpace == ':' && !line.substring(end).contains('{') -> SyntaxTokenType.PROPERTY
                    else -> SyntaxTokenType.VARIABLE
                }
            }
            return when {
                slice == "true" || slice == "false" || slice == "null" || slice == "None" || slice == "nil" ->
                    SyntaxTokenType.BOOLEAN_LITERAL
                slice in descriptor.keywords -> SyntaxTokenType.KEYWORD
                nextNonSpace == '(' -> SyntaxTokenType.FUNCTION_NAME
                ch.isUpperCase() -> SyntaxTokenType.TYPE_IDENTIFIER
                nextNonSpace == '=' && descriptor.supportsXmlAttributes -> SyntaxTokenType.ATTRIBUTE_NAME
                start > 0 && line[start - 1] == '.' -> SyntaxTokenType.PROPERTY
                else -> SyntaxTokenType.VARIABLE
            }
        }
        return SyntaxTokenType.OPERATOR
    }

    private fun isHexColor(token: String): Boolean {
        if (!token.startsWith("#")) return false
        val afterHash = token.substring(1)
        return afterHash.length in setOf(3, 4, 6, 8) &&
            afterHash.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    private fun tokenizeDocumentFallback(lines: List<String>): List<List<SyntaxToken>> {
        var inBlockComment = false
        var inMultiLineString = false
        val result = ArrayList<List<SyntaxToken>>(lines.size)

        for (line in lines) {
            val tokens = ArrayList<SyntaxToken>()
            val state = tokenizeLineStateful(line, inBlockComment, inMultiLineString, tokens)
            inBlockComment = state.first
            inMultiLineString = state.second
            result.add(tokens)
        }
        return result
    }

    private fun tokenizeLineStateful(
        line: String,
        initialBlockComment: Boolean,
        initialMultiLineString: Boolean,
        outTokens: MutableList<SyntaxToken>
    ): Pair<Boolean, Boolean> {
        var inBlockComment = initialBlockComment
        var inMultiString = initialMultiLineString
        val len = line.length
        var i = 0

        val descriptor = languageDescriptor
        val blockStart = descriptor.blockCommentStart
        val blockEnd = descriptor.blockCommentEnd
        val lineComment = descriptor.lineCommentPrefix
        val keywords = descriptor.keywords
        val isStylesheet = descriptor.isStylesheetLanguage
        val supportsXmlAttributes = descriptor.supportsXmlAttributes

        while (i < len) {
            if (inBlockComment && blockEnd != null) {
                val endIdx = line.indexOf(blockEnd, i)
                if (endIdx < 0) {
                    outTokens.add(SyntaxToken(SyntaxTokenType.COMMENT_BLOCK, i, len, line.substring(i)))
                    return true to inMultiString
                } else {
                    val stop = endIdx + blockEnd.length
                    outTokens.add(SyntaxToken(SyntaxTokenType.COMMENT_BLOCK, i, stop, line.substring(i, stop)))
                    i = stop
                    inBlockComment = false
                    continue
                }
            }

            if (inMultiString) {
                val endIdx = line.indexOf("\"\"\"", i)
                if (endIdx < 0) {
                    outTokens.add(SyntaxToken(SyntaxTokenType.STRING_LITERAL, i, len, line.substring(i)))
                    return inBlockComment to true
                } else {
                    val stop = endIdx + 3
                    outTokens.add(SyntaxToken(SyntaxTokenType.STRING_LITERAL, i, stop, line.substring(i, stop)))
                    i = stop
                    inMultiString = false
                    continue
                }
            }

            val ch = line[i]

            // Whitespace
            if (ch.isWhitespace()) {
                val start = i
                while (i < len && line[i].isWhitespace()) i++
                outTokens.add(SyntaxToken(SyntaxTokenType.WHITESPACE, start, i, line.substring(start, i)))
                continue
            }

            // Line comment
            if (lineComment != null && line.startsWith(lineComment, i)) {
                outTokens.add(SyntaxToken(SyntaxTokenType.COMMENT_LINE, i, len, line.substring(i)))
                break
            }

            // Block comment
            if (blockStart != null && blockEnd != null && line.startsWith(blockStart, i)) {
                val isDoc = line.startsWith("/**", i) || line.startsWith("///", i)
                val tokenType = if (isDoc) SyntaxTokenType.DOC_COMMENT else SyntaxTokenType.COMMENT_BLOCK
                val searchFrom = i + blockStart.length
                val endIdx = line.indexOf(blockEnd, searchFrom)
                if (endIdx < 0) {
                    outTokens.add(SyntaxToken(tokenType, i, len, line.substring(i)))
                    inBlockComment = true
                    break
                } else {
                    val stop = endIdx + blockEnd.length
                    outTokens.add(SyntaxToken(tokenType, i, stop, line.substring(i, stop)))
                    i = stop
                    continue
                }
            }

            // Triple-quoted string
            if (line.startsWith("\"\"\"", i)) {
                val searchFrom = i + 3
                val endIdx = line.indexOf("\"\"\"", searchFrom)
                if (endIdx < 0) {
                    outTokens.add(SyntaxToken(SyntaxTokenType.STRING_LITERAL, i, len, line.substring(i)))
                    inMultiString = true
                    break
                } else {
                    val stop = endIdx + 3
                    outTokens.add(SyntaxToken(SyntaxTokenType.STRING_LITERAL, i, stop, line.substring(i, stop)))
                    i = stop
                    continue
                }
            }

            // Single/double/backtick string literals
            if (ch == '"' || ch == '\'' || ch == '`') {
                val quote = ch
                val start = i
                i++
                var escaped = false
                while (i < len) {
                    val c = line[i++]
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == quote) {
                        break
                    }
                }
                outTokens.add(SyntaxToken(SyntaxTokenType.STRING_LITERAL, start, i, line.substring(start, i)))
                continue
            }

            // Annotations / decorators / SCSS @directives (@Override, @Composable, @mixin, @include, @media, @keyframes)
            if (ch == '@' && i + 1 < len && (line[i + 1].isLetter() || line[i + 1] == '_' || (isStylesheet && line[i + 1] == '-'))) {
                val start = i
                i++
                while (i < len && (line[i].isLetterOrDigit() || line[i] == '_' || line[i] == '.' || (isStylesheet && line[i] == '-'))) i++
                outTokens.add(SyntaxToken(SyntaxTokenType.ANNOTATION, start, i, line.substring(start, i)))
                continue
            }

            // SCSS/CSS Specific Lexical Rules
            if (isStylesheet) {
                // 1. !important / !default / !global / !optional flags
                if (ch == '!' && i + 1 < len && line[i + 1].isLetter()) {
                    val start = i
                    i++
                    while (i < len && line[i].isLetter()) i++
                    val bangWord = line.substring(start, i).lowercase()
                    val tokType = if (bangWord in SCSS_BANG_FLAGS) SyntaxTokenType.KEYWORD else SyntaxTokenType.OPERATOR
                    outTokens.add(SyntaxToken(tokType, start, i, line.substring(start, i)))
                    continue
                }

                // 2. Pseudo-classes (&:hover, &:focus, &:active, :hover, :focus, :active, :disabled, :checked)
                if (line.startsWith("&:", i) && i + 2 < len && line[i + 2].isLetter()) {
                    val start = i
                    i += 2
                    while (i < len && (line[i].isLetterOrDigit() || line[i] == '-')) i++
                    outTokens.add(SyntaxToken(SyntaxTokenType.KEYWORD, start, i, line.substring(start, i)))
                    continue
                }
                if (ch == ':' && i + 1 < len && line[i + 1].isLetter()) {
                    var j = i + 1
                    while (j < len && (line[j].isLetterOrDigit() || line[j] == '-')) j++
                    val candidatePseudo = line.substring(i + 1, j).lowercase()
                    if (candidatePseudo in SCSS_PSEUDO_CLASSES) {
                        outTokens.add(SyntaxToken(SyntaxTokenType.KEYWORD, i, j, line.substring(i, j)))
                        i = j
                        continue
                    }
                }

                // 3. Hex color literals (#0d6efd, #1e293b, #fff, #1e293bcc) vs ID selectors (#showcase-mdi-container)
                if (ch == '#' && i + 1 < len && (line[i + 1].isLetterOrDigit() || line[i + 1] == '_' || line[i + 1] == '-')) {
                    val start = i
                    i++
                    while (i < len && (line[i].isLetterOrDigit() || line[i] == '_' || line[i] == '-')) i++
                    val afterHash = line.substring(start + 1, i)
                    val isHexColor = afterHash.length in setOf(3, 4, 6, 8) &&
                        afterHash.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
                    val tokType = if (isHexColor) SyntaxTokenType.NUMBER_LITERAL else SyntaxTokenType.TAG_NAME
                    outTokens.add(SyntaxToken(tokType, start, i, line.substring(start, i)))
                    continue
                }

                // 4. Custom genericui:* tag selectors (e.g. genericui:mdicontainer, genericui:mdiwindow, genericui:card)
                if (line.regionMatches(i, "genericui:", 0, 10, ignoreCase = true)) {
                    val start = i
                    i += 10
                    while (i < len && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == '_')) i++
                    outTokens.add(SyntaxToken(SyntaxTokenType.TAG_NAME, start, i, line.substring(start, i)))
                    continue
                }
            }

            // XML / HTML / SVG tags
            if (supportsXmlAttributes && ch == '<') {
                val start = i
                i++
                if (i < len && line[i] == '/') i++
                while (i < len && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == ':' || line[i] == '_')) i++
                if (i > start + 1) {
                    outTokens.add(SyntaxToken(SyntaxTokenType.TAG_NAME, start, i, line.substring(start, i)))
                    continue
                } else {
                    i = start
                }
            }

            // Number literals (hex, binary, float, int, and CSS units like px, rem, %, s, ms, deg, vh, vw)
            if (ch.isDigit() || (ch == '.' && i + 1 < len && line[i + 1].isDigit())) {
                val start = i
                if (ch == '0' && i + 1 < len && (line[i + 1] == 'x' || line[i + 1] == 'X' || line[i + 1] == 'b' || line[i + 1] == 'B')) {
                    i += 2
                    while (i < len && (line[i].isLetterOrDigit() || line[i] == '_')) i++
                } else {
                    while (i < len && (line[i].isDigit() || line[i] == '.' || (!isStylesheet && (line[i] == '_' || line[i] == 'e' || line[i] == 'E' || line[i] == 'f' || line[i] == 'F' || line[i] == 'L')))) i++
                    if (isStylesheet && i < len) {
                        if (line[i] == '%') {
                            i++
                        } else if (line[i].isLetter()) {
                            val unitStart = i
                            while (i < len && line[i].isLetter()) i++
                            val unit = line.substring(unitStart, i).lowercase()
                            if (unit !in SCSS_UNITS) {
                                i = unitStart
                            }
                        }
                    }
                }
                outTokens.add(SyntaxToken(SyntaxTokenType.NUMBER_LITERAL, start, i, line.substring(start, i)))
                continue
            }

            // Identifiers, Keywords, Booleans, Types, Functions, SCSS Variables/Properties/Tags
            if (ch.isLetter() || ch == '_' || ch == '$') {
                val start = i
                while (i < len && (line[i].isLetterOrDigit() || line[i] == '_' || line[i] == '$' || line[i] == '-')) i++
                val word = line.substring(start, i)
                val nextNonSpace = line.substring(i).firstOrNull { !it.isWhitespace() }

                val type = if (isStylesheet) {
                    val lower = word.lowercase()
                    when {
                        word.startsWith("$") -> SyntaxTokenType.VARIABLE
                        lower == "true" || lower == "false" || lower == "null" -> SyntaxTokenType.BOOLEAN_LITERAL
                        nextNonSpace == '(' -> SyntaxTokenType.FUNCTION_NAME
                        lower in SCSS_PROPERTY_SET && nextNonSpace == ':' -> SyntaxTokenType.PROPERTY
                        start > 0 && line[start - 1] == '.' -> SyntaxTokenType.PROPERTY
                        lower in SCSS_TAG_SET -> SyntaxTokenType.TAG_NAME
                        lower in keywords -> SyntaxTokenType.KEYWORD
                        nextNonSpace == ':' && !line.substring(i).contains('{') -> SyntaxTokenType.PROPERTY
                        else -> SyntaxTokenType.VARIABLE
                    }
                } else {
                    when {
                        word == "true" || word == "false" || word == "null" || word == "None" || word == "nil" ->
                            SyntaxTokenType.BOOLEAN_LITERAL
                        word in keywords ->
                            SyntaxTokenType.KEYWORD
                        nextNonSpace == '(' ->
                            SyntaxTokenType.FUNCTION_NAME
                        word.first().isUpperCase() ->
                            SyntaxTokenType.TYPE_IDENTIFIER
                        nextNonSpace == '=' && supportsXmlAttributes ->
                            SyntaxTokenType.ATTRIBUTE_NAME
                        start > 0 && line[start - 1] == '.' ->
                            SyntaxTokenType.PROPERTY
                        else ->
                            SyntaxTokenType.VARIABLE
                    }
                }
                outTokens.add(SyntaxToken(type, start, i, word))
                continue
            }

            // Operators & Punctuation
            val start = i
            i++
            val tokenType = if (ch in "{}()[].,;:") SyntaxTokenType.PUNCTUATION else SyntaxTokenType.OPERATOR
            outTokens.add(SyntaxToken(tokenType, start, i, line.substring(start, i)))
        }

        return inBlockComment to inMultiString
    }

    companion object {
        private val SCSS_BANG_FLAGS = setOf(
            "!important", "!default", "!global", "!optional"
        )

        private val SCSS_PSEUDO_CLASSES = setOf(
            "hover", "focus", "focus-visible", "active", "disabled", "checked",
            "first-child", "last-child", "nth-child", "root", "before", "after"
        )

        private val SCSS_UNITS = setOf(
            "px", "rem", "em", "vh", "vw", "vmin", "vmax", "deg", "rad", "turn", "s", "ms", "fr", "ch", "pt"
        )

        private val SCSS_PROPERTY_SET: Set<String> = ScssLanguageSupport.SCSS_PROPERTIES.toSet()

        private val SCSS_TAG_SET: Set<String> = ScssLanguageSupport.HTML_COMPAT_TAGS.toSet()

        fun keywordsFor(language: CodeLanguage): Set<String> =
            CodeLanguageRegistry.forLanguage(language).keywords

        fun keywordsFor(descriptor: CodeLanguageDescriptor): Set<String> = descriptor.keywords
    }
}
