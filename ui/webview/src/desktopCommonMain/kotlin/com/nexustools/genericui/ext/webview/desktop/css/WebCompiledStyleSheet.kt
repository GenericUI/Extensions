package com.nexustools.genericui.ext.webview.desktop.css

/**
 * Viewport-independent compiled stylesheet containing typed [rules], `@keyframes` [keyframes],
 * and `@import` dependency hashes [imports].
 */
data class WebCompiledStyleSheet(
    val sourceUrl: String,
    val sourceSha256Hex: String,
    val rules: List<WebCompiledRule>,
    val keyframes: List<WebCompiledKeyframe> = emptyList(),
    val imports: List<WebCompiledImportRef> = emptyList(),
    val layerOrder: List<String> = emptyList(),
    val fontFaces: List<Map<String, String>> = emptyList(),
    val registeredProperties: List<Map<String, String>> = emptyList()
)
