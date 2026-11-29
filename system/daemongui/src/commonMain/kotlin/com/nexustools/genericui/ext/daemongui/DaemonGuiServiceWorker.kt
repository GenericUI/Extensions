package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.ext.serviceworker.ServiceWorker

/**
 * [ServiceWorker] subclass integrating [DaemonSupervisor], [DaemonIpcBridge], and [DaemonTrayManager]
 * so running `daemongui` registers system tray controls, local `knode:extensions:ipc` management,
 * and daemon process supervision as a managed background service.
 */
open class DaemonGuiServiceWorker : ServiceWorker() {

    val ipcBridge: DaemonIpcBridge = DaemonIpcBridge()
    val supervisor: DaemonSupervisor = DaemonSupervisor(ipcBridge = ipcBridge)
    val trayManager: DaemonTrayManager = DaemonTrayManager(
        supervisor = supervisor,
        onOpenDashboard = { onOpenDashboardRequested() },
        onOpenSettings = { onOpenSettingsRequested() },
        onViewLogs = { onViewLogsRequested() },
        onQuit = {
            supervisor.stop("Quit requested from tray")
            stopSelf()
        }
    )

    private var listenerDispose: (() -> Unit)? = null

    open fun createDaemonSpec(): DaemonSpec = DaemonGuiExtension.options.toDaemonSpec()

    open fun configureCustomTrayActions(): List<DaemonTrayMenuAction> = emptyList()

    open fun onOpenDashboardRequested() {
        if (supportsFragmentLaunch && FragmentRegistry.canInstantiate(DaemonDashboardFragment::class)) {
            startFragment<DaemonDashboardFragment>()
        } else {
            openMainWindow("/dashboard")
        }
    }

    open fun onOpenSettingsRequested() {
        if (supportsFragmentLaunch && FragmentRegistry.canInstantiate(DaemonSettingsFragment::class)) {
            startFragment<DaemonSettingsFragment>()
        } else {
            openMainWindow("/settings")
        }
    }

    open fun onViewLogsRequested() {
        if (supportsFragmentLaunch && FragmentRegistry.canInstantiate(DaemonLogViewerFragment::class)) {
            startFragment<DaemonLogViewerFragment>()
        } else {
            openMainWindow("/logs")
        }
    }

    override fun onStart() {
        super.onStart()
        val spec = createDaemonSpec()
        supervisor.configure(spec)
        ipcBridge.bindSupervisor(supervisor)

        val endpointName = spec.ipcEndpoint?.takeIf { it.isNotBlank() } ?: spec.daemonId
        if (ipcBridge.isSupported && endpointName.isNotBlank()) {
            ipcBridge.startServer(endpointName)
        }

        for (action in configureCustomTrayActions()) {
            trayManager.addCustomAction(action)
        }

        listenerDispose = supervisor.addListener(object : DaemonSupervisorListener {
            override fun onStateChanged(
                previous: DaemonLifecycleState,
                current: DaemonLifecycleState,
                reason: String?
            ) {
                trayManager.refreshTray(this@DaemonGuiServiceWorker)
            }
        })

        trayManager.refreshTray(this)

        if (spec.autoStart && (spec.executablePath.isNotBlank() || !spec.ipcEndpoint.isNullOrBlank())) {
            supervisor.start()
        }
    }

    override fun onStop() {
        listenerDispose?.invoke()
        listenerDispose = null
        supervisor.stop("ServiceWorker stopping")
        ipcBridge.close()
        supervisor.dispose()
        super.onStop()
    }
}
