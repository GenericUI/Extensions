package com.nexustools.genericui.ext.daemongui

/**
 * Declarative system tray menu item / quick action wired by [DaemonTrayManager].
 */
data class DaemonTrayMenuAction(
    val id: String,
    val label: String,
    val order: Int = 100,
    val enabled: Boolean = true,
    val checked: Boolean? = null,
    val isSeparator: Boolean = false,
    val shortcut: String? = null,
    val onClick: () -> Unit = {}
) {
    companion object {
        const val ACTION_START: String = "daemon.tray.start"
        const val ACTION_STOP: String = "daemon.tray.stop"
        const val ACTION_RESTART: String = "daemon.tray.restart"
        const val ACTION_OPEN_DASHBOARD: String = "daemon.tray.openDashboard"
        const val ACTION_OPEN_SETTINGS: String = "daemon.tray.openSettings"
        const val ACTION_VIEW_LOGS: String = "daemon.tray.viewLogs"
        const val ACTION_QUIT: String = "daemon.tray.quit"
    }
}
