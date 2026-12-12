package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.daemon.DaemonExitCodes

/**
 * Structured diagnostic report captured when a supervised daemon fails to configure,
 * locate, spawn, initialize, or connect over local IPC.
 */
data class DaemonStartupFailure(
    val daemonId: String,
    val displayName: String,
    val stage: String,
    val summary: String,
    val executablePath: String = "",
    val ipcEndpoint: String = "",
    val exitCode: Int? = null,
    val signal: String? = null,
    val stackTrace: String = "",
    val recentLogs: List<String> = emptyList()
) {
    fun formatCopyableReport(): String = buildString {
        val resolvedName = displayName.ifBlank { daemonId.ifBlank { "Daemon" } }
        appendLine("Daemon: $resolvedName ($daemonId)")
        appendLine("Stage: $stage")
        appendLine("Summary: $summary")
        if (executablePath.isNotBlank()) {
            appendLine("Executable: $executablePath")
        }
        if (ipcEndpoint.isNotBlank()) {
            appendLine("IPC Endpoint: $ipcEndpoint")
        }
        if (exitCode != null || !signal.isNullOrBlank()) {
            val parts = buildList {
                if (exitCode != null) {
                    add("code=$exitCode (${DaemonExitCodes.describe(exitCode)})")
                }
                if (!signal.isNullOrBlank()) {
                    add("signal=$signal")
                }
            }
            appendLine("Exit: ${parts.joinToString(", ")}")
        }
        if (stackTrace.isNotBlank()) {
            appendLine()
            appendLine("Stack Trace:")
            appendLine(stackTrace.trimEnd())
        }
        if (recentLogs.isNotEmpty()) {
            appendLine()
            appendLine("Recent Logs:")
            for (line in recentLogs) {
                appendLine(line)
            }
        }
    }.trimEnd()
}
