package com.nexustools.genericui.ext.webview.desktop.css

/**
 * Dependency record for an `@import` stylesheet resolved during compilation, used for cache invalidation.
 */
data class WebCompiledImportRef(
    val resolvedUrl: String,
    val contentSha256Hex: String,
    val etag: String? = null,
    val lastModified: String? = null
)
