package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.style.css.CssProperty

/**
 * Deferred CSS declaration whose final typed value depends on runtime `var(--*)` substitution,
 * `inherit`/`initial`/`unset`, `currentColor`, or custom-property math evaluation.
 */
data class WebDeferredVarDecl(
    val propertyName: String,
    val cssProperty: CssProperty?,
    val important: Boolean,
    val rawValue: String,
    val tokens: List<WebDeferredVarToken>,
    val hasMathFunc: Boolean
)
