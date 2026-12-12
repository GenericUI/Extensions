package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.ext.daemongui.supervisor.DaemonExecutableLocator
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonLaunchTarget
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonOptions
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.knode.schema.ObjectSchema

/**
 * Runtime options propagated from `genericui { extensions { daemonGui { ... } } }`
 * into [DaemonGuiExtension], plus optional UI [settingsSchema].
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
    val openWindowOnLaunch: Boolean = false,
    val settingsSchema: ObjectSchema? = null,
    val runtimeDir: String = ""
) {
    fun toDaemonOptions(): DaemonOptions = DaemonOptions(
        daemonId = daemonId,
        displayName = daemonDisplayName,
        executableName = daemonExecutableName,
        ipcEndpointName = ipcEndpointName,
        autoStart = true,
        runtimeDir = runtimeDir
    )

    fun toDaemonSpec(): DaemonSpec {
        val baseSpec = toDaemonOptions().toDaemonSpec()
        if (daemonExecutableName.isBlank()) {
            return baseSpec
        }
        val target = DaemonExecutableLocator.resolve(this)
        val resolvedPath = when (target) {
            is DaemonLaunchTarget.NativeExecutable -> target.path
            is DaemonLaunchTarget.JvmMainClass -> target.javaExecutable
        }
        return baseSpec.copy(
            executablePath = resolvedPath,
            launchTarget = target
        )
    }
}
