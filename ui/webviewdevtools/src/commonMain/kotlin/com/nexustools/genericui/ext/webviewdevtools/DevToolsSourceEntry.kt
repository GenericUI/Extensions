package com.nexustools.genericui.ext.webviewdevtools

/**
 * Script or stylesheet source entry tracked by the Sources inspector alongside its NJS/GUIC cache badge.
 */
data class DevToolsSourceEntry(
    val scriptId: String,
    val url: String,
    val sourceType: String,
    val cacheStatus: String,
    val sourceText: String = ""
)
