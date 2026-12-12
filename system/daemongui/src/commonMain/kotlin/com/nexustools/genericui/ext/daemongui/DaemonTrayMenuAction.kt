package com.nexustools.genericui.ext.daemongui

import com.nexustools.knode.daemon.DaemonActionIds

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
        const val ACTION_START: String = DaemonActionIds.START
        const val ACTION_STOP: String = DaemonActionIds.STOP
        const val ACTION_RESTART: String = DaemonActionIds.RESTART
        const val ACTION_OPEN_DASHBOARD: String = DaemonActionIds.OPEN_DASHBOARD
        const val ACTION_OPEN_SETTINGS: String = DaemonActionIds.OPEN_SETTINGS
        const val ACTION_VIEW_LOGS: String = DaemonActionIds.VIEW_LOGS
        const val ACTION_QUIT: String = DaemonActionIds.QUIT
    }
}
