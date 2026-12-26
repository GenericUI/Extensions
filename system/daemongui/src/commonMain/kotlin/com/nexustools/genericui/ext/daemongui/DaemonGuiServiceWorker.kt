package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.dialog.Dialogs
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonExecutableNotFoundException
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonStartupFailure
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorIpcService
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorListener
import com.nexustools.genericui.ext.serviceworker.ServiceWorker
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.schema.ObjectSchema
import kotlinx.coroutines.CancellationException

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
        },
        onStartRequested = { startOrRetryDaemon() },
        onRestartRequested = { restartDaemon() }
    )

    private var listenerDispose: (() -> Unit)? = null
    private var activeErrorDialog: DaemonStartErrorDialog? = null

    open fun createDaemonSpec(): DaemonSpec = DaemonGuiExtension.options.toDaemonSpec()

    open fun createSettingsSchema(): ObjectSchema? = DaemonGuiExtension.resolveSettingsSchema()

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

    open fun startOrRetryDaemon() {
        val resolvedSpec = try {
            createDaemonSpec()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            val fallback = buildFallbackSpecFromOptions()
            if (supervisor.currentSpec == null) {
                supervisor.configure(fallback)
            }
            val failure = buildSpecResolutionFailure(t, supervisor.currentSpec ?: fallback)
            supervisor.appendLog(DaemonLogLevel.ERROR, "supervisor", failure.summary)
            if (listenerDispose != null) {
                supervisor.reportStartupFailure(failure)
            } else {
                onDaemonStartupError(failure)
            }
            trayManager.refreshTray(this)
            return
        }

        val current = supervisor.currentSpec
        if (current == null ||
            current.executablePath != resolvedSpec.executablePath ||
            current.launchTarget != resolvedSpec.launchTarget ||
            current.ipcEndpoint != resolvedSpec.ipcEndpoint ||
            current.daemonId != resolvedSpec.daemonId ||
            current.displayName != resolvedSpec.displayName
        ) {
            supervisor.configure(resolvedSpec)
        }
        supervisor.start()
    }

    open fun restartDaemon() {
        val current = supervisor.currentSpec
        if (current == null || (current.executablePath.isBlank() && current.launchTarget == null)) {
            startOrRetryDaemon()
            return
        }
        supervisor.restart()
    }

    protected open fun onDaemonStartupError(failure: DaemonStartupFailure) {
        val report = failure.formatCopyableReport()
        supervisor.appendLog(DaemonLogLevel.ERROR, "daemongui", report)
        if (!GenericUI.isInitialized) return

        GenericUiThreading.runOnUi {
            val factory = GenericUI.activeFactory ?: return@runOnUi
            if (factory.supportsDialogWindows) {
                val existing = activeErrorDialog
                if (existing != null && existing.isWindowShown) {
                    existing.update(failure) { startOrRetryDaemon() }
                    existing.bringToFront()
                } else {
                    val dialog = DaemonStartErrorDialog(
                        initialFailure = failure,
                        onRetry = { startOrRetryDaemon() }
                    )
                    dialog.onCloseHandler = {
                        if (activeErrorDialog === dialog) {
                            activeErrorDialog = null
                        }
                    }
                    activeErrorDialog = dialog
                    dialog.open(ownerWindow = null)
                }
            } else {
                Dialogs.alert(
                    title = "Failed to Start ${failure.displayName.ifBlank { failure.daemonId }}",
                    message = report,
                    type = BootstrapType.DANGER
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        DaemonGuiExtension.activeSupervisor = supervisor
        DaemonGuiExtension.activeIpcBridge = ipcBridge
        createSettingsSchema()?.let { schema ->
            DaemonGuiExtension.settingsSchema = schema
        }

        var specFailure: DaemonStartupFailure? = null
        val spec = try {
            createDaemonSpec()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            val fallback = buildFallbackSpecFromOptions()
            specFailure = buildSpecResolutionFailure(t, fallback)
            fallback
        }

        supervisor.configure(spec)
        ipcBridge.serve(DaemonSupervisorIpcService(supervisor))

        val endpointName = spec.ipcEndpoint?.takeIf { it.isNotBlank() } ?: spec.daemonId
        if (ipcBridge.isSupported && endpointName.isNotBlank()) {
            ipcBridge.startServer(endpointName)
        }
        supervisor.skipSelfIpcLogSync = ipcBridge.isServerRunning && spec.executablePath.isBlank() && spec.launchTarget == null

        for (action in configureCustomTrayActions()) {
            trayManager.addCustomAction(action)
        }

        listenerDispose?.invoke()
        listenerDispose = supervisor.addListener(object : DaemonSupervisorListener {
            override fun onStateChanged(
                previous: DaemonLifecycleState,
                current: DaemonLifecycleState,
                reason: String?
            ) {
                trayManager.refreshTray(this@DaemonGuiServiceWorker)
            }

            override fun onStartupError(failure: DaemonStartupFailure) {
                onDaemonStartupError(failure)
            }
        })

        trayManager.refreshTray(this)

        if (specFailure != null) {
            supervisor.appendLog(DaemonLogLevel.ERROR, "supervisor", specFailure.summary)
            supervisor.reportStartupFailure(specFailure)
        } else if (spec.autoStart && (spec.executablePath.isNotBlank() || !spec.ipcEndpoint.isNullOrBlank())) {
            supervisor.start()
        }
    }

    override fun onStop() {
        listenerDispose?.invoke()
        listenerDispose = null
        if (GenericUI.isInitialized) {
            GenericUiThreading.runOnUi {
                activeErrorDialog?.close()
                activeErrorDialog = null
            }
        } else {
            activeErrorDialog = null
        }
        supervisor.stop("ServiceWorker stopping")
        ipcBridge.close()
        supervisor.dispose()
        if (DaemonGuiExtension.activeSupervisor === supervisor) {
            DaemonGuiExtension.activeSupervisor = null
        }
        if (DaemonGuiExtension.activeIpcBridge === ipcBridge) {
            DaemonGuiExtension.activeIpcBridge = null
        }
        super.onStop()
    }

    private fun buildFallbackSpecFromOptions(): DaemonSpec {
        val opts = DaemonGuiExtension.options
        return DaemonSpec(
            daemonId = opts.daemonId.ifBlank { "daemon" },
            displayName = opts.daemonDisplayName.ifBlank { opts.daemonId.ifBlank { "Daemon" } },
            executablePath = "",
            ipcEndpoint = opts.ipcEndpointName.takeIf { it.isNotBlank() },
            autoStart = false,
            runtimeDir = opts.runtimeDir
        )
    }

    private fun buildSpecResolutionFailure(
        t: Throwable,
        spec: DaemonSpec
    ): DaemonStartupFailure {
        val opts = DaemonGuiExtension.options
        val stage = if (t is DaemonExecutableNotFoundException) "locate" else "configure"
        return DaemonStartupFailure(
            daemonId = spec.daemonId,
            displayName = spec.displayName,
            stage = stage,
            summary = t.message?.takeIf { it.isNotBlank() }
                ?: "Failed to locate or configure daemon (${t::class.simpleName ?: "Throwable"})",
            executablePath = opts.daemonExecutableName,
            ipcEndpoint = opts.ipcEndpointName,
            stackTrace = t.stackTraceToString(),
            recentLogs = supervisor.logs.tail(25).map { it.formatLine() }
        )
    }
}
