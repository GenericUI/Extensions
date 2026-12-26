package com.nexustools.genericui.ext.codeeditor.analysis

import com.nexustools.knode.codeanalysis.AnalysisWorkspace
import com.nexustools.knode.codeanalysis.CodeAnalysisService
import com.nexustools.knode.codeanalysis.DocumentSymbolNode
import com.nexustools.knode.codeanalysis.LintDiagnostic
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Manages open files, active tab selection, analysis state, and symbol/diagnostic snapshots
 * for an [IdeWorkspaceComposite].
 */
class IdeWorkspaceController(
    val analysisService: CodeAnalysisService = CodeAnalysisService()
) {
    private val logger = NullLogger("codeeditor", "workspace-controller")
    private val filesByUri = LinkedHashMap<String, IdeWorkspaceProjectFile>()
    private val textByUri = LinkedHashMap<String, String>()
    private val diagnosticsByUri = LinkedHashMap<String, List<LintDiagnostic>>()

    val workspace: AnalysisWorkspace
        get() = analysisService.workspace

    var activeFileUri: String? = null
        private set

    var onStateChanged: (() -> Unit)? = null

    fun openFile(file: IdeWorkspaceProjectFile, makeActive: Boolean = true): IdeWorkspaceProjectFile {
        val normUri = workspace.normalizeUri(file.uri)
        val stored = file.copy(uri = normUri)
        filesByUri[normUri] = stored
        textByUri[normUri] = stored.initialText
        analysisService.openDocument(normUri, stored.initialText, stored.language.name.lowercase())
        diagnosticsByUri[normUri] = analysisService.diagnosticsFor(normUri)
        if (makeActive || activeFileUri == null) {
            activeFileUri = normUri
        }
        logger.debug("Opened workspace file:", normUri)
        onStateChanged?.invoke()
        return stored
    }

    fun closeFile(uri: String): Boolean {
        val normUri = workspace.normalizeUri(uri)
        val removed = filesByUri.remove(normUri) ?: return false
        textByUri.remove(normUri)
        diagnosticsByUri.remove(normUri)
        analysisService.closeDocument(normUri)
        if (activeFileUri == removed.uri) {
            activeFileUri = filesByUri.keys.firstOrNull()
        }
        onStateChanged?.invoke()
        return true
    }

    fun selectFile(uri: String): Boolean {
        val normUri = workspace.normalizeUri(uri)
        if (normUri !in filesByUri) return false
        if (activeFileUri != normUri) {
            activeFileUri = normUri
            onStateChanged?.invoke()
        }
        return true
    }

    fun updateFileText(uri: String, newText: String): List<LintDiagnostic> {
        val normUri = workspace.normalizeUri(uri)
        val existing = filesByUri[normUri] ?: return emptyList()
        textByUri[normUri] = newText
        val isDirty = newText != existing.initialText
        filesByUri[normUri] = existing.copy(isDirty = isDirty)
        analysisService.updateDocument(normUri, newText, existing.language.name.lowercase())
        val lints = analysisService.diagnosticsFor(normUri)
        diagnosticsByUri[normUri] = lints
        onStateChanged?.invoke()
        return lints
    }

    fun files(): List<IdeWorkspaceProjectFile> = filesByUri.values.toList()

    fun fileText(uri: String): String? = textByUri[workspace.normalizeUri(uri)]

    fun activeFile(): IdeWorkspaceProjectFile? = activeFileUri?.let { filesByUri[it] }

    fun activeDiagnostics(): List<LintDiagnostic> =
        activeFileUri?.let { diagnosticsByUri[it] }.orEmpty()

    fun allDiagnostics(): List<LintDiagnostic> =
        diagnosticsByUri.values.flatten()

    fun activeSymbols(): List<DocumentSymbolNode> =
        activeFileUri?.let { analysisService.documentSymbols(it) }.orEmpty()
}
