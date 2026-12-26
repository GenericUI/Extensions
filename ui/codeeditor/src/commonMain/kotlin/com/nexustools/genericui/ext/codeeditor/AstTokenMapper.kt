package com.nexustools.genericui.ext.codeeditor

import com.nexustools.knode.ast.lex.TokenBuffer
import com.nexustools.knode.ast.model.AstDiagnostic
import com.nexustools.knode.ast.model.AstDiagnosticSeverity
import com.nexustools.knode.ast.model.AstFoldingRange
import com.nexustools.knode.ast.model.AstLanguageId
import com.nexustools.knode.ast.model.AstTokenCategory
import com.nexustools.knode.ast.registry.AstLanguagePlugin
import com.nexustools.knode.ast.registry.AstLanguageRegistry
import com.nexustools.knode.ast.source.SourceDocument
import com.nexustools.knode.codeanalysis.LintDiagnostic
import com.nexustools.knode.codeanalysis.LintSeverity
import com.nexustools.knode.codeanalysis.SemanticToken
import com.nexustools.knode.codeanalysis.SemanticTokenType

/**
 * Internal mapping utilities translating `knode:extensions:ast` and `knode:extensions:codeanalysis`
 * models into `:extensions:ui:codeeditor` types.
 */
internal object AstTokenMapper {

    private const val CATEGORY_MASK: Int = 0xFF

    fun resolvePlugin(descriptor: CodeLanguageDescriptor): AstLanguagePlugin? {
        val candidateId = mapToAstLanguageId(descriptor.id)
        AstLanguageRegistry.getById(candidateId)?.let { return it }
        AstLanguageRegistry.getById(descriptor.id.lowercase())?.let { return it }
        for (ext in descriptor.extensions) {
            AstLanguageRegistry.findByExtension(ext)?.let { return it }
        }
        return null
    }

    fun mapToAstLanguageId(descriptorId: String): String = when (descriptorId.trim().uppercase()) {
        "KOTLIN" -> AstLanguageId.KOTLIN
        "JAVA" -> AstLanguageId.JAVA
        "TYPESCRIPT" -> AstLanguageId.TYPESCRIPT
        "JAVASCRIPT" -> AstLanguageId.JAVASCRIPT
        "PYTHON" -> AstLanguageId.PYTHON
        "C" -> AstLanguageId.C
        "CPP" -> AstLanguageId.CPP
        "CSHARP" -> AstLanguageId.CSHARP
        "RUST" -> AstLanguageId.RUST
        "GO" -> AstLanguageId.GO
        "GLSL" -> AstLanguageId.GLSL
        "XML", "SVG_XML", "HTML" -> AstLanguageId.HTML
        "CSS", "SCSS" -> AstLanguageId.CSS
        "JSON" -> AstLanguageId.JSON
        "YAML" -> AstLanguageId.YAML
        "TOML" -> AstLanguageId.TOML
        "MARKDOWN" -> AstLanguageId.MARKDOWN
        "SQL" -> AstLanguageId.SQL
        "SHELL" -> AstLanguageId.SHELL
        else -> descriptorId.trim().lowercase()
    }

    fun mapAstCategory(category: AstTokenCategory): SyntaxTokenType = when (category) {
        AstTokenCategory.KEYWORD,
        AstTokenCategory.SOFT_KEYWORD,
        AstTokenCategory.CONTROL_KEYWORD -> SyntaxTokenType.KEYWORD
        AstTokenCategory.TYPE_IDENTIFIER -> SyntaxTokenType.TYPE_IDENTIFIER
        AstTokenCategory.FUNCTION_IDENTIFIER -> SyntaxTokenType.FUNCTION_NAME
        AstTokenCategory.PROPERTY_IDENTIFIER,
        AstTokenCategory.PARAMETER_IDENTIFIER -> SyntaxTokenType.PROPERTY
        AstTokenCategory.IDENTIFIER -> SyntaxTokenType.VARIABLE
        AstTokenCategory.STRING,
        AstTokenCategory.STRING_TEMPLATE_DELIMITER,
        AstTokenCategory.STRING_ESCAPE,
        AstTokenCategory.REGEX -> SyntaxTokenType.STRING_LITERAL
        AstTokenCategory.NUMBER,
        AstTokenCategory.CSS_UNIT,
        AstTokenCategory.CSS_COLOR -> SyntaxTokenType.NUMBER_LITERAL
        AstTokenCategory.COMMENT -> SyntaxTokenType.COMMENT_LINE
        AstTokenCategory.DOC_COMMENT -> SyntaxTokenType.DOC_COMMENT
        AstTokenCategory.ANNOTATION,
        AstTokenCategory.PREPROCESSOR -> SyntaxTokenType.ANNOTATION
        AstTokenCategory.OPERATOR -> SyntaxTokenType.OPERATOR
        AstTokenCategory.PUNCTUATION -> SyntaxTokenType.PUNCTUATION
        AstTokenCategory.TAG,
        AstTokenCategory.SELECTOR -> SyntaxTokenType.TAG_NAME
        AstTokenCategory.ATTRIBUTE_NAME -> SyntaxTokenType.ATTRIBUTE_NAME
        AstTokenCategory.WHITESPACE,
        AstTokenCategory.NEWLINE -> SyntaxTokenType.WHITESPACE
        AstTokenCategory.INVALID,
        AstTokenCategory.EOF -> SyntaxTokenType.PLAIN
    }

    fun mapSemanticTokenType(type: SemanticTokenType): SyntaxTokenType = when (type) {
        SemanticTokenType.NAMESPACE,
        SemanticTokenType.TYPE,
        SemanticTokenType.CLASS,
        SemanticTokenType.ENUM,
        SemanticTokenType.INTERFACE,
        SemanticTokenType.STRUCT,
        SemanticTokenType.TYPE_PARAMETER -> SyntaxTokenType.TYPE_IDENTIFIER
        SemanticTokenType.FUNCTION,
        SemanticTokenType.METHOD,
        SemanticTokenType.MACRO -> SyntaxTokenType.FUNCTION_NAME
        SemanticTokenType.PROPERTY,
        SemanticTokenType.ENUM_MEMBER -> SyntaxTokenType.PROPERTY
        SemanticTokenType.PARAMETER,
        SemanticTokenType.VARIABLE -> SyntaxTokenType.VARIABLE
        SemanticTokenType.KEYWORD -> SyntaxTokenType.KEYWORD
        SemanticTokenType.COMMENT -> SyntaxTokenType.COMMENT_LINE
        SemanticTokenType.STRING -> SyntaxTokenType.STRING_LITERAL
        SemanticTokenType.NUMBER -> SyntaxTokenType.NUMBER_LITERAL
        SemanticTokenType.OPERATOR -> SyntaxTokenType.OPERATOR
    }

    fun mapLintSeverity(severity: LintSeverity): CodeDiagnosticSeverity = when (severity) {
        LintSeverity.ERROR -> CodeDiagnosticSeverity.ERROR
        LintSeverity.WARNING -> CodeDiagnosticSeverity.WARNING
        LintSeverity.INFO -> CodeDiagnosticSeverity.INFO
        LintSeverity.HINT -> CodeDiagnosticSeverity.HINT
    }

    fun mapAstDiagnosticSeverity(severity: AstDiagnosticSeverity): CodeDiagnosticSeverity = when (severity) {
        AstDiagnosticSeverity.ERROR -> CodeDiagnosticSeverity.ERROR
        AstDiagnosticSeverity.WARNING -> CodeDiagnosticSeverity.WARNING
        AstDiagnosticSeverity.INFO -> CodeDiagnosticSeverity.INFO
        AstDiagnosticSeverity.HINT -> CodeDiagnosticSeverity.HINT
    }

    fun convertAstFoldingRanges(ranges: List<AstFoldingRange>, lineCount: Int): List<CodeFoldingRegion> {
        if (ranges.isEmpty() || lineCount <= 1) return emptyList()
        val maxLine = (lineCount - 1).coerceAtLeast(0)
        return ranges.mapNotNull { range ->
            val start = (range.startLine - 1).coerceIn(0, maxLine)
            val end = (range.endLine - 1).coerceIn(start, maxLine)
            if (end > start) {
                CodeFoldingRegion(
                    startLine = start,
                    endLine = end,
                    placeholder = range.placeholder.ifEmpty { "..." }
                )
            } else {
                null
            }
        }.distinctBy { it.startLine to it.endLine }.sortedBy { it.startLine }
    }

    fun convertLintDiagnostics(lints: List<LintDiagnostic>, text: String): List<CodeDiagnostic> {
        if (lints.isEmpty()) return emptyList()
        val doc = SourceDocument("buffer", text)
        return lints.map { lint ->
            val startPos = offsetToCursor(doc, lint.range.start)
            val endPos = offsetToCursor(doc, lint.range.end)
            CodeDiagnostic(
                range = TextRange(startPos, endPos),
                message = lint.message,
                severity = mapLintSeverity(lint.severity),
                code = lint.code,
                quickFixes = lint.quickFixes.map { it.title }
            )
        }
    }

    fun convertAstDiagnostics(diagnostics: List<AstDiagnostic>, text: String): List<CodeDiagnostic> {
        if (diagnostics.isEmpty()) return emptyList()
        val doc = SourceDocument("buffer", text)
        return diagnostics.map { diag ->
            val startPos = offsetToCursor(doc, diag.range.start)
            val endPos = offsetToCursor(doc, diag.range.end)
            CodeDiagnostic(
                range = TextRange(startPos, endPos),
                message = diag.message,
                severity = mapAstDiagnosticSeverity(diag.severity),
                code = diag.code
            )
        }
    }

    fun convertSemanticTokens(tokens: List<SemanticToken>, lines: List<String>): List<List<SyntaxToken>> {
        val result = ArrayList<MutableList<SyntaxToken>>(lines.size)
        for (i in lines.indices) {
            result.add(mutableListOf())
        }
        if (tokens.isEmpty() || lines.isEmpty()) return result

        val text = lines.joinToString("\n")
        val doc = SourceDocument("buffer", text)

        for (sem in tokens) {
            val startOffset = sem.range.start.coerceIn(0, text.length)
            val endOffset = sem.range.end.coerceIn(startOffset, text.length)
            if (startOffset >= endOffset) continue
            val startPos = doc.positionAt(startOffset)
            val endPos = doc.positionAt(endOffset)
            val startLine = (startPos.line - 1).coerceIn(0, lines.lastIndex)
            val endLine = (endPos.line - 1).coerceIn(startLine, lines.lastIndex)
            val tokenType = mapSemanticTokenType(sem.type)
            for (lineIdx in startLine..endLine) {
                val lineText = lines[lineIdx]
                val colStart = (if (lineIdx == startLine) startPos.column - 1 else 0).coerceIn(0, lineText.length)
                val colEnd = (if (lineIdx == endLine) endPos.column - 1 else lineText.length).coerceIn(colStart, lineText.length)
                if (colStart < colEnd) {
                    result[lineIdx].add(
                        SyntaxToken(
                            type = tokenType,
                            startColumn = colStart,
                            endColumn = colEnd,
                            text = lineText.substring(colStart, colEnd)
                        )
                    )
                }
            }
        }
        for (lineTokens in result) {
            lineTokens.sortBy { it.startColumn }
        }
        return result
    }

    fun cursorToOffset(text: String, position: CursorPosition): Int {
        var line = 0
        var idx = 0
        while (idx < text.length && line < position.line) {
            if (text[idx] == '\n') line++
            idx++
        }
        val lineEnd = text.indexOf('\n', idx).let { if (it < 0) text.length else it }
        return (idx + position.column).coerceIn(idx, lineEnd)
    }

    fun offsetToCursor(doc: SourceDocument, offset: Int): CursorPosition {
        val clamped = offset.coerceIn(0, doc.length)
        val pos = doc.positionAt(clamped)
        return CursorPosition(
            line = (pos.line - 1).coerceAtLeast(0),
            column = (pos.column - 1).coerceAtLeast(0)
        )
    }

    fun hasPackedCategoryOrdinals(buffer: TokenBuffer): Boolean {
        val size = buffer.size
        if (size == 0) return false
        for (i in 0 until size) {
            val catOrd = buffer.flagsAt(i) and CATEGORY_MASK
            if (catOrd != 0 && catOrd < AstTokenCategory.entries.size) {
                return true
            }
        }
        return false
    }

    fun decodePackedCategory(flags: Int): AstTokenCategory {
        val ordinal = flags and CATEGORY_MASK
        val entries = AstTokenCategory.entries
        return if (ordinal in entries.indices) entries[ordinal] else AstTokenCategory.IDENTIFIER
    }
}
