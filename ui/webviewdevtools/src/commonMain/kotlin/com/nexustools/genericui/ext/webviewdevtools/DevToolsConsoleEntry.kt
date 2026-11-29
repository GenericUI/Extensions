package com.nexustools.genericui.ext.webviewdevtools

/**
 * Captured JavaScript console entry or uncaught runtime exception in DevTools.
 */
data class DevToolsConsoleEntry(
    val id: Long,
    val level: String,
    val message: String,
    val sourceId: String = "",
    val line: Int = 0,
    val timestampMs: Double = 0.0,
    val isException: Boolean = false
)
