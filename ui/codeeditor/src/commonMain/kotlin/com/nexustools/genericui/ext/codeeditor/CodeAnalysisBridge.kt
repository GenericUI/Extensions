package com.nexustools.genericui.ext.codeeditor

import com.nexustools.knode.ast.source.TextRange as AstTextRange
import com.nexustools.knode.codeanalysis.CodeAnalysisService
import com.nexustools.knode.codeanalysis.CodeFormatOptions
import com.nexustools.knode.codeanalysis.CodeRefactoringService
import com.nexustools.knode.codeanalysis.DocumentLocation
import com.nexustools.knode.codeanalysis.DocumentSymbolNode
import com.nexustools.knode.codeanalysis.HoverInfo
import com.nexustools.knode.codeanalysis.LintDiagnostic
import com.nexustools.knode.codeanalysis.SemanticToken
import com.nexustools.knode.codeanalysis.WorkspaceEdit
import com.nexustools.knode.codeanalysis.CompletionItemKind as AnalysisCompletionKind
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Connects an [IdeCodeEditor] to `knode:extensions:codeanalysis` for live semantic tokens,
 * AST-backed folding, diagnostics/lint gutter & squiggles, completion, hover, signature help,
 * go-to-definition (`F12` / `Ctrl+Click`), and refactoring hooks (rename, format, code actions).
 */
class CodeAnalysisBridge(
    val editor: IdeCodeEditor,
    val documentUri: String,
    val analysisService: CodeAnalysisService = CodeAnalysisService()
) {
    private val logger = NullLogger("codeeditor", "analysis-bridge")

    val refactoringService: CodeRefactoringService
        get() = analysisService.refactoring

    var onDiagnosticsUpdated: ((List<LintDiagnostic>) -> Unit)? = null
    var onDefinitionResolved: ((List<DocumentLocation>) -> Unit)? = null
    var onRenameEditPrepared: ((WorkspaceEdit) -> Unit)? = null

    private var previousCompletionProvider: CodeCompletionProvider? = editor.completionProvider
    private var previousHoverProvider: CodeHoverProvider? = editor.hoverProvider
    private var previousSignatureHelpProvider: CodeSignatureHelpProvider? = editor.signatureHelpProvider
    private var previousCodeActionHandler: CodeActionHandler? = editor.codeActionHandler
    private var previousGoToDefinition: ((CursorPosition) -> Unit)? = editor.onGoToDefinition
    private var previousCtrlClickDefinition: ((CursorPosition) -> Unit)? = editor.onCtrlClickDefinition
    private var previousRenameRequested: ((CursorPosition) -> Unit)? = editor.onRenameRequested
    private var previousFormatRequested: (() -> Unit)? = editor.onFormatDocumentRequested

    init {
        editor.documentUri = documentUri
        val languageId = AstTokenMapper.mapToAstLanguageId(editor.languageDescriptor.id)
        analysisService.openDocument(documentUri, editor.getText(), languageId)

        editor.completionProvider = CodeCompletionProvider { document, cursor, _ ->
            val docText = document.getText()
            val offset = AstTokenMapper.cursorToOffset(docText, cursor)
            val langId = AstTokenMapper.mapToAstLanguageId(editor.languageDescriptor.id)
            analysisService.updateDocument(documentUri, docText, langId)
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

        editor.hoverProvider = CodeHoverProvider { document, cursor ->
            val offset = AstTokenMapper.cursorToOffset(document.getText(), cursor)
            analysisService.hoverAt(documentUri, offset)?.contents
        }

        editor.signatureHelpProvider = CodeSignatureHelpProvider { document, cursor ->
            val offset = AstTokenMapper.cursorToOffset(document.getText(), cursor)
            val info = analysisService.signatureHelpAt(documentUri, offset) ?: return@CodeSignatureHelpProvider emptyList()
            info.signatures.map { it.label }
        }

        editor.codeActionHandler = CodeActionHandler { document, cursor, _ ->
            val offset = AstTokenMapper.cursorToOffset(document.getText(), cursor)
            analysisService.codeActionsAt(documentUri, AstTextRange.of(offset, offset)).map { it.title }
        }

        val definitionHook: (CursorPosition) -> Unit = { pos ->
            val locations = definitionAt(pos)
            onDefinitionResolved?.invoke(locations)
        }
        editor.onGoToDefinition = definitionHook
        editor.onCtrlClickDefinition = definitionHook

        editor.onRenameRequested = { pos ->
            val edit = renameSymbolAt(pos, editor.document.extractWordPrefixAt(pos))
            onRenameEditPrepared?.invoke(edit)
        }

        editor.onFormatDocumentRequested = {
            formatDocument()
        }

        refreshDiagnostics()
        logger.debug("Attached CodeAnalysisBridge for", documentUri)
    }

    fun syncAndAnalyze(): List<LintDiagnostic> {
        val langId = AstTokenMapper.mapToAstLanguageId(editor.languageDescriptor.id)
        analysisService.updateDocument(documentUri, editor.getText(), langId)
        refreshSemanticTokens()
        return refreshDiagnostics()
    }

    fun refreshDiagnostics(): List<LintDiagnostic> {
        val lints = analysisService.diagnosticsFor(documentUri)
        editor.applyLintDiagnostics(lints)
        onDiagnosticsUpdated?.invoke(lints)
        return lints
    }

    fun refreshSemanticTokens(): List<SemanticToken> {
        val tokens = analysisService.semanticTokens(documentUri)
        editor.applySemanticTokens(tokens)
        return tokens
    }

    fun documentSymbols(): List<DocumentSymbolNode> =
        analysisService.documentSymbols(documentUri)

    fun definitionAt(position: CursorPosition): List<DocumentLocation> {
        val offset = AstTokenMapper.cursorToOffset(editor.getText(), position)
        return analysisService.definitionAt(documentUri, offset)
    }

    fun hoverAt(position: CursorPosition): HoverInfo? {
        val offset = AstTokenMapper.cursorToOffset(editor.getText(), position)
        return analysisService.hoverAt(documentUri, offset)
    }

    fun renameSymbolAt(position: CursorPosition, newName: String): WorkspaceEdit {
        val offset = AstTokenMapper.cursorToOffset(editor.getText(), position)
        return refactoringService.renameSymbol(documentUri, offset, newName)
    }

    fun formatDocument(options: CodeFormatOptions = CodeFormatOptions()): Boolean {
        val edits = analysisService.formatDocument(documentUri, options)
        if (edits.isEmpty()) return false
        val current = editor.getText()
        val sorted = edits.sortedByDescending { it.range.start }
        val builder = StringBuilder(current)
        for (edit in sorted) {
            val s = edit.range.start.coerceIn(0, builder.length)
            val e = edit.range.end.coerceIn(s, builder.length)
            builder.deleteRange(s, e).insert(s, edit.newText)
        }
        val formatted = builder.toString()
        if (formatted != current) {
            editor.setText(formatted)
            syncAndAnalyze()
            return true
        }
        return false
    }

    fun detach() {
        editor.completionProvider = previousCompletionProvider
        editor.hoverProvider = previousHoverProvider
        editor.signatureHelpProvider = previousSignatureHelpProvider
        editor.codeActionHandler = previousCodeActionHandler
        editor.onGoToDefinition = previousGoToDefinition
        editor.onCtrlClickDefinition = previousCtrlClickDefinition
        editor.onRenameRequested = previousRenameRequested
        editor.onFormatDocumentRequested = previousFormatRequested
        analysisService.closeDocument(documentUri)
        logger.debug("Detached CodeAnalysisBridge from", documentUri)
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
}
