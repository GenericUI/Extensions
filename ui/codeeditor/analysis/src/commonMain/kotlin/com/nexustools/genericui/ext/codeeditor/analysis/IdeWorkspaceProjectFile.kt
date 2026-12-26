package com.nexustools.genericui.ext.codeeditor.analysis

import com.nexustools.genericui.ext.codeeditor.CodeLanguage

/**
 * Metadata and editable state for a file open inside an [IdeWorkspaceController].
 */
data class IdeWorkspaceProjectFile(
    val uri: String,
    val displayName: String,
    val language: CodeLanguage,
    val initialText: String,
    val isDirty: Boolean = false
)
