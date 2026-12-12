package com.nexustools.genericui.ext.daemongui.supervisor

/**
 * Runtime options describing a managed daemon binary, IPC endpoint, and supervision defaults,
 * convertible into a [DaemonSpec].
 */
data class DaemonOptions(
    val daemonId: String = "daemon",
    val displayName: String = "Daemon",
    val executableName: String = "",
    val ipcEndpointName: String = "",
    val autoStart: Boolean = true,
    val restartOnCrash: Boolean = true,
    val maxRestartAttempts: Int = 5,
    val restartBackoffMs: Long = 1_000L,
    val maxRestartBackoffMs: Long = 30_000L,
    val healthCheckIntervalMs: Long = 5_000L,
    val shutdownGraceMs: Long = 5_000L,
    val workingDir: String? = null,
    val runtimeDir: String = "",
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val logBufferCapacity: Int = 2_000,
    val initialSettings: Map<String, Any?> = emptyMap()
) {
    fun toDaemonSpec(): DaemonSpec = DaemonSpec(
        daemonId = daemonId,
        displayName = displayName,
        executablePath = executableName,
        args = args,
        workingDir = workingDir,
        runtimeDir = runtimeDir,
        ipcEndpoint = ipcEndpointName.takeIf { it.isNotBlank() },
        autoStart = autoStart,
        restartOnCrash = restartOnCrash,
        maxRestartAttempts = maxRestartAttempts,
        restartBackoffMs = restartBackoffMs,
        maxRestartBackoffMs = maxRestartBackoffMs,
        healthCheckIntervalMs = healthCheckIntervalMs,
        shutdownGraceMs = shutdownGraceMs,
        env = env,
        logBufferCapacity = logBufferCapacity,
        initialSettings = initialSettings,
        trayTooltip = displayName
    )
}
