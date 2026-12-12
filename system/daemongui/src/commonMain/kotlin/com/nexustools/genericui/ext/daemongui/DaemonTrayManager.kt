package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.serviceworker.ServiceWorker
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Wires a [DaemonSupervisor] to a [ServiceWorker] system tray icon, dynamic tooltip,
 * status line, and Quick Actions (`Start`, `Stop`, `Restart`, `Open Dashboard`,
 * `Open Settings`, `View Logs`, `Quit`).
 */
class DaemonTrayManager(
    val supervisor: DaemonSupervisor,
    var onOpenDashboard: () -> Unit = {},
    var onOpenSettings: () -> Unit = {},
    var onViewLogs: () -> Unit = {},
    var onQuit: () -> Unit = { supervisor.stop("Tray quit") },
    var onStartRequested: (() -> Unit)? = null,
    var onRestartRequested: (() -> Unit)? = null
) {
    private val lock = KNodePlatformLock()
    private val customActions = mutableListOf<DaemonTrayMenuAction>()

    fun addCustomAction(action: DaemonTrayMenuAction) {
        lock.withLock {
            customActions.removeAll { it.id == action.id }
            customActions.add(action)
        }
    }

    fun removeCustomAction(actionId: String) {
        lock.withLock {
            customActions.removeAll { it.id == actionId }
        }
    }

    fun clearCustomActions() {
        lock.withLock {
            customActions.clear()
        }
    }

    fun resolveTooltip(state: DaemonLifecycleState = supervisor.state): String {
        val spec = supervisor.currentSpec ?: return "DaemonGui — ${state.displayName}"
        return spec.resolvedTooltip(state)
    }

    fun buildActions(state: DaemonLifecycleState = supervisor.state): List<DaemonTrayMenuAction> {
        val spec = supervisor.currentSpec
        val label = spec?.displayName?.ifBlank { spec.daemonId } ?: "Daemon"
        val canStart = state == DaemonLifecycleState.STOPPED ||
            state == DaemonLifecycleState.CRASHED ||
            state == DaemonLifecycleState.UNCONFIGURED
        val canStop = state.isActive
        val canRestart = state != DaemonLifecycleState.UNCONFIGURED && state != DaemonLifecycleState.STOPPING

        val extras = lock.withLock { customActions.sortedBy { it.order } }

        return buildList {
            add(
                DaemonTrayMenuAction(
                    id = "daemon.tray.statusHeader",
                    label = "$label — ${state.displayName}",
                    order = 0,
                    enabled = false
                )
            )
            add(
                DaemonTrayMenuAction(
                    id = DaemonTrayMenuAction.ACTION_START,
                    label = "Start",
                    order = 10,
                    enabled = canStart,
                    onClick = { onStartRequested?.invoke() ?: supervisor.start() }
                )
            )
            add(
                DaemonTrayMenuAction(
                    id = DaemonTrayMenuAction.ACTION_STOP,
                    label = "Stop",
                    order = 20,
                    enabled = canStop,
                    onClick = { supervisor.stop() }
                )
            )
            add(
                DaemonTrayMenuAction(
                    id = DaemonTrayMenuAction.ACTION_RESTART,
                    label = "Restart",
                    order = 30,
                    enabled = canRestart,
                    onClick = { onRestartRequested?.invoke() ?: supervisor.restart() }
                )
            )
            add(DaemonTrayMenuAction(id = "daemon.tray.sep1", label = "", order = 40, isSeparator = true))
            add(
                DaemonTrayMenuAction(
                    id = DaemonTrayMenuAction.ACTION_OPEN_DASHBOARD,
                    label = "Open Dashboard",
                    order = 50,
                    onClick = onOpenDashboard
                )
            )
            add(
                DaemonTrayMenuAction(
                    id = DaemonTrayMenuAction.ACTION_OPEN_SETTINGS,
                    label = "Open Settings...",
                    order = 60,
                    onClick = onOpenSettings
                )
            )
            add(
                DaemonTrayMenuAction(
                    id = DaemonTrayMenuAction.ACTION_VIEW_LOGS,
                    label = "View Logs...",
                    order = 70,
                    onClick = onViewLogs
                )
            )
            addAll(extras)
            add(DaemonTrayMenuAction(id = "daemon.tray.sep2", label = "", order = 900, isSeparator = true))
            add(
                DaemonTrayMenuAction(
                    id = DaemonTrayMenuAction.ACTION_QUIT,
                    label = "Quit",
                    order = 1_000,
                    onClick = onQuit
                )
            )
        }
    }

    fun buildContextMenu(state: DaemonLifecycleState = supervisor.state): ContextMenu {
        val menu = ContextMenu()
        for (action in buildActions(state)) {
            if (action.isSeparator) {
                menu.addSeparator()
            } else {
                val item = MenuItem(
                    label = action.label,
                    shortcutText = action.shortcut,
                    checked = action.checked ?: false,
                    disabled = !action.enabled,
                    onClick = if (action.enabled) action.onClick else null
                )
                menu.addItem(item)
            }
        }
        return menu
    }

    fun refreshTray(serviceWorker: ServiceWorker) {
        if (!serviceWorker.supportsSystemTray) return
        val current = supervisor.state
        serviceWorker.setTrayTooltip(resolveTooltip(current))
        serviceWorker.setTrayMenu(buildContextMenu(current))
    }
}
