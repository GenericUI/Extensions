package com.nexustools.genericui.ext.codeeditor

/**
 * Pluggable hover documentation provider invoked by [IdeCodeEditor] when the user hovers over a
 * symbol or token at a specific [CursorPosition].
 */
fun interface CodeHoverProvider {
    fun provideHover(
        document: CodeDocumentBuffer,
        position: CursorPosition
    ): String?
}
