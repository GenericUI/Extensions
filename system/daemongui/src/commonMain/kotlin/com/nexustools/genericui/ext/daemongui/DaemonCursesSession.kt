package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.schema.ObjectSchema

/**
 * Headless / direct terminal TUI attach helper creating a `:common` [FragmentHostFragment]
 * hosting [DaemonDashboardFragment], [DaemonSettingsFragment], and [DaemonLogViewerFragment]
 * without requiring desktop GUI windows or tray support.
 */
class DaemonCursesSession(
    val supervisor: DaemonSupervisor,
    val ipcBridge: DaemonIpcBridge? = null,
    appTitle: String = supervisor.currentSpec?.displayName ?: "DaemonGui Console",
    settingsSchema: ObjectSchema? = DaemonGuiExtension.resolveSettingsSchema()
) : Disposable {

    val dashboardFragment: DaemonDashboardFragment = DaemonDashboardFragment(supervisor)
    val settingsFragment: DaemonSettingsFragment = DaemonSettingsFragment(
        initialSchema = settingsSchema,
        initialValues = supervisor.currentSettingsSnapshot(),
        ipcBridge = ipcBridge
    )
    val logViewerFragment: DaemonLogViewerFragment = DaemonLogViewerFragment(supervisor.logs).apply {
        bindSupervisor(supervisor)
    }

    val hostFragment: FragmentHostFragment = FragmentHostFragment(appTitle = appTitle)

    override var isDisposed: Boolean = false
        private set

    val activeRoute: String?
        get() = hostFragment.currentFragment?.routeKey?.takeIf { it.isNotBlank() }

    init {
        dashboardFragment.onOpenSettings = { openSettings() }
        dashboardFragment.onOpenLogs = { openLogs() }

        hostFragment.registerRoute("dashboard", DaemonDashboardFragment::class, "Dashboard") {
            dashboardFragment
        }
        hostFragment.registerRoute("settings", DaemonSettingsFragment::class, "Settings") {
            settingsFragment
        }
        hostFragment.registerRoute("logs", DaemonLogViewerFragment::class, "Logs") {
            logViewerFragment
        }
        hostFragment.setRootFragment(dashboardFragment, route = "dashboard")
    }

    fun connectIpc(endpointName: String, runtimeDir: String = ""): Boolean {
        val bridge = ipcBridge ?: return false
        val connected = bridge.connectClient(endpointName, runtimeDir)
        if (connected) {
            supervisor.attachToRunningIpc(
                reason = "Attached via Curses IPC '$endpointName'",
                bridgeOverride = bridge
            )
        }
        return connected
    }

    fun openDashboard() {
        navigateTo("dashboard")
    }

    fun openSettings() {
        navigateTo("settings")
    }

    fun openLogs() {
        navigateTo("logs")
    }

    fun navigateTo(route: String) {
        if (isDisposed) return
        hostFragment.navigateToRoute(route)
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        hostFragment.dispose()
    }
}
