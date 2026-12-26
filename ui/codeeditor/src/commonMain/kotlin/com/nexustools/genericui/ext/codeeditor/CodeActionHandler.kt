package com.nexustools.genericui.ext.codeeditor

/**
 * Pluggable handler invoked by [IdeCodeEditor] when the user triggers quick-fix / code actions
 * (e.g. `Ctrl+.`).
 */
fun interface CodeActionHandler {
    fun getActions(
        document: CodeDocumentBuffer,
        position: CursorPosition,
        diagnostics: List<CodeDiagnostic>
    ): List<String>
}
