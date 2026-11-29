package com.nexustools.genericui.ext.daemongui

/**
 * Runtime options propagated from `genericui { extensions { daemonGui { ... } } }`
 * into [DaemonGuiExtension].
 */
data class DaemonGuiOptions(
    val daemonId: String = "daemon",
    val daemonDisplayName: String = "Daemon",
    val daemonExecutableName: String = "",
    val ipcEndpointName: String = "",
    val autoStartOnLogin: Boolean = false,
    val enableRemoteBridge: Boolean = false,
    val enableCursesAttach: Boolean = true,
    val trayIcon: String? = null,
    val openWindowOnLaunch: Boolean = false
) {
    fun toDaemonSpec(): DaemonSpec = DaemonSpec(
        daemonId = daemonId,
        displayName = daemonDisplayName,
        executablePath = daemonExecutableName,
        ipcEndpoint = ipcEndpointName.takeIf { it.isNotBlank() },
        autoStart = true,
        trayTooltip = daemonDisplayName
    )
}
