package com.nexustools.genericui.ext.codeeditor.analysis

import com.nexustools.genericui.ext.codeeditor.CodeCompletionProvider
import com.nexustools.genericui.ext.codeeditor.CodeDiagnostic
import com.nexustools.genericui.ext.codeeditor.CodeDiagnosticSeverity
import com.nexustools.genericui.ext.codeeditor.CompletionItem
import com.nexustools.genericui.ext.codeeditor.CompletionItemKind
import com.nexustools.genericui.ext.codeeditor.CursorPosition
import com.nexustools.genericui.ext.codeeditor.IdeCodeEditor
import com.nexustools.genericui.ext.codeeditor.TextRange
import com.nexustools.knode.codeanalysis.AnalysisWorkspace
import com.nexustools.knode.codeanalysis.CodeAnalysisService
import com.nexustools.knode.codeanalysis.CodeRefactoringService
import com.nexustools.knode.codeanalysis.DocumentLocation
import com.nexustools.knode.codeanalysis.DocumentSymbolNode
import com.nexustools.knode.codeanalysis.HoverInfo
import com.nexustools.knode.codeanalysis.LintDiagnostic
import com.nexustools.knode.codeanalysis.LintSeverity
import com.nexustools.knode.codeanalysis.WorkspaceEdit
import com.nexustools.knode.codeanalysis.CompletionItemKind as AnalysisCompletionKind
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Binds an [IdeCodeEditor] and document URI to [AnalysisWorkspace], [CodeAnalysisService],
 * and [CodeRefactoringService] for live indexing, diagnostics, completion, hover, and refactoring.
 */
class CodeAnalysisEditorBridge(
    val editor: IdeCodeEditor,
    val documentUri: String,
    val analysisService: CodeAnalysisService = CodeAnalysisService()
) {
    private val logger = NullLogger("codeeditor", "analysis-bridge")

    val workspace: AnalysisWorkspace
        get() = analysisService.workspace

    val refactoringService: CodeRefactoringService
        get() = analysisService.refactoring

    var onDiagnosticsUpdated: ((List<LintDiagnostic>) -> Unit)? = null

    init {
        analysisService.openDocument(documentUri, editor.document.getText(), editor.language.name.lowercase())
        editor.completionProvider = CodeCompletionProvider { document, cursor, _ ->
            val docText = document.getText()
            val offset = positionToOffset(docText, cursor)
            analysisService.updateDocument(documentUri, docText, editor.language.name.lowercase())
            analysisService.completionsAt(documentUri, offset).map { item ->
                CompletionItem(
                    label = item.label,
                    insertText = item.insertText ?: item.label,
                    kind = mapCompletionKind(item.kind),
                    detail = item.detail,
                    documentation = item.documentation
                )
            }
        }
        refreshDiagnostics()
        logger.debug("Bound CodeAnalysisEditorBridge to", documentUri)
    }

    fun syncAndAnalyze(): List<LintDiagnostic> {
        analysisService.updateDocument(documentUri, editor.document.getText(), editor.language.name.lowercase())
        return refreshDiagnostics()
    }

    fun refreshDiagnostics(): List<LintDiagnostic> {
        val lints = analysisService.diagnosticsFor(documentUri)
        val docText = editor.document.getText()
        val editorDiagnostics = lints.map { lint ->
            CodeDiagnostic(
                range = TextRange(
                    start = offsetToPosition(docText, lint.range.start),
                    end = offsetToPosition(docText, lint.range.end)
                ),
                message = lint.message,
                severity = mapSeverity(lint.severity),
                code = lint.source
            )
        }
        editor.setDiagnostics(editorDiagnostics)
        onDiagnosticsUpdated?.invoke(lints)
        return lints
    }

    fun documentSymbols(): List<DocumentSymbolNode> =
        analysisService.documentSymbols(documentUri)

    fun definitionAt(position: CursorPosition): List<DocumentLocation> {
        val offset = positionToOffset(editor.document.getText(), position)
        return analysisService.definitionAt(documentUri, offset)
    }

    fun hoverAt(position: CursorPosition): HoverInfo? {
        val offset = positionToOffset(editor.document.getText(), position)
        return analysisService.hoverAt(documentUri, offset)
    }

    fun renameSymbolAt(position: CursorPosition, newName: String): WorkspaceEdit {
        val offset = positionToOffset(editor.document.getText(), position)
        return refactoringService.renameSymbol(documentUri, offset, newName)
    }

    fun detach() {
        editor.completionProvider = null
        analysisService.closeDocument(documentUri)
        logger.debug("Detached CodeAnalysisEditorBridge from", documentUri)
    }

    private fun mapSeverity(severity: LintSeverity): CodeDiagnosticSeverity = when (severity) {
        LintSeverity.ERROR -> CodeDiagnosticSeverity.ERROR
        LintSeverity.WARNING -> CodeDiagnosticSeverity.WARNING
        LintSeverity.INFO -> CodeDiagnosticSeverity.INFO
        LintSeverity.HINT -> CodeDiagnosticSeverity.INFO
    }

    private fun mapCompletionKind(kind: AnalysisCompletionKind): CompletionItemKind = when (kind) {
        AnalysisCompletionKind.KEYWORD -> CompletionItemKind.KEYWORD
        AnalysisCompletionKind.FUNCTION,
        AnalysisCompletionKind.METHOD -> CompletionItemKind.FUNCTION
        AnalysisCompletionKind.CLASS,
        AnalysisCompletionKind.INTERFACE,
        AnalysisCompletionKind.ENUM,
        AnalysisCompletionKind.STRUCT,
        AnalysisCompletionKind.TYPE_PARAMETER -> CompletionItemKind.CLASS
        AnalysisCompletionKind.VARIABLE,
        AnalysisCompletionKind.FIELD,
        AnalysisCompletionKind.PROPERTY,
        AnalysisCompletionKind.CONSTANT -> CompletionItemKind.VARIABLE
        else -> CompletionItemKind.SNIPPET
    }

    companion object {
        fun positionToOffset(text: String, position: CursorPosition): Int {
            var line = 0
            var idx = 0
            while (idx < text.length && line < position.line) {
                if (text[idx] == '\n') line++
                idx++
            }
            return (idx + position.column).coerceIn(0, text.length)
        }

        fun offsetToPosition(text: String, offset: Int): CursorPosition {
            val clamped = offset.coerceIn(0, text.length)
            var line = 0
            var col = 0
            for (i in 0 until clamped) {
                if (text[i] == '\n') {
                    line++
                    col = 0
                } else {
                    col++
                }
            }
            return CursorPosition(line, col)
        }
    }
}
