package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.daemon.DaemonLifecycleState

/**
 * Configuration specification describing a managed local daemon binary or JVM entrypoint,
 * IPC endpoint, restart backoff policy, and health check cadence.
 */
data class DaemonSpec(
    val daemonId: String = "daemon",
    val displayName: String = "Daemon",
    val executablePath: String = "",
    val args: List<String> = emptyList(),
    val workingDir: String? = null,
    val runtimeDir: String = "",
    val ipcEndpoint: String? = null,
    val autoStart: Boolean = true,
    val restartOnCrash: Boolean = true,
    val maxRestartAttempts: Int = 5,
    val restartBackoffMs: Long = 1_000L,
    val healthCheckIntervalMs: Long = 5_000L,
    val trayTooltip: String? = null,
    val maxRestartBackoffMs: Long = 30_000L,
    val healthDegradedThreshold: Int = 2,
    val healthMissThreshold: Int = 3,
    val shutdownGraceMs: Long = 5_000L,
    val env: Map<String, String> = emptyMap(),
    val logBufferCapacity: Int = 2_000,
    val initialSettings: Map<String, Any?> = emptyMap(),
    val launchTarget: DaemonLaunchTarget? = null,
    val captureStdoutWhenIpcLogsActive: Boolean = false
) {
    fun resolvedTooltip(state: DaemonLifecycleState): String {
        val base = trayTooltip?.takeIf { it.isNotBlank() } ?: displayName.ifBlank { daemonId }
        return "$base — ${state.displayName}"
    }
}
