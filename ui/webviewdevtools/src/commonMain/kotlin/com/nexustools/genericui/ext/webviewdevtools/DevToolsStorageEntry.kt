package com.nexustools.genericui.ext.webviewdevtools

/**
 * Key-value entry displayed and edited inside the Application `localStorage` / `sessionStorage` tables.
 */
data class DevToolsStorageEntry(
    val key: String,
    val value: String
)
