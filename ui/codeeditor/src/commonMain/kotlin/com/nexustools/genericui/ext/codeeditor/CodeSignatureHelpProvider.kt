package com.nexustools.genericui.ext.codeeditor

/**
 * Pluggable call-signature help provider invoked by [IdeCodeEditor] to display active function or
 * method signatures and parameter hints.
 */
fun interface CodeSignatureHelpProvider {
    fun provideSignatureHelp(
        document: CodeDocumentBuffer,
        position: CursorPosition
    ): List<String>
}
