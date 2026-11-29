package com.nexustools.genericui.ext.webview.desktop.css

/**
 * Pre-tokenized segment of a CSS value containing `var(--name[, fallback])` references.
 */
sealed interface WebDeferredVarToken {
    data class Literal(val text: String) : WebDeferredVarToken
    data class VarRef(
        val name: String,
        val fallback: List<WebDeferredVarToken> = emptyList()
    ) : WebDeferredVarToken
}
