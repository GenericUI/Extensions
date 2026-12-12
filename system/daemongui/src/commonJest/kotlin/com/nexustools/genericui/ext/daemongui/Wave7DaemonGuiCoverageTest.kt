package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.NativeUninitializedException
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessHandle
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessSpawner
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.daemon.DaemonMetricsSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.StringFieldSpec
import kotlinx.coroutines.delay

private class W7DaemonProcessHandle(
    override val pid: Long? = 7777L
) : DaemonProcessHandle {
    override var isAlive: Boolean = true
    override fun writeStdin(bytes: ByteArray): Boolean = true
    override fun onStdoutLine(listener: (String) -> Unit): () -> Unit = {}
    override fun onStderrLine(listener: (String) -> Unit): () -> Unit = {}
    override fun onExit(listener: (Int?, String?) -> Unit): () -> Unit = {}
    override fun kill(signal: String): Boolean {
        isAlive = false
        return true
    }
    override fun close() {}
}

private class W7DaemonProcessSpawner : DaemonProcessSpawner {
    override val isSupported: Boolean = true
    override fun spawn(spec: DaemonSpec): DaemonProcessHandle = W7DaemonProcessHandle()
}

@JestSuite
val wave7DaemonGuiCoverageSuite: JestSuiteNode = jestSuite("Wave7DaemonGuiCoverageTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTests()
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTests()
    }

    it("covers DaemonTrayManager defaults, start/stop/restart actions, checked/disabled menu items, and DaemonCursesSession defaults", timeoutMs = 10_000L) {
        val spawner = W7DaemonProcessSpawner()
        val supervisor = DaemonSupervisor(processSpawner = spawner)
        val tray = DaemonTrayManager(supervisor)

        // Unconfigured defaults
        expect(tray.resolveTooltip()).toEqual("DaemonGui — Unconfigured")
        val unconfActions = tray.buildActions()
        expect(unconfActions.first { it.id == "daemon.tray.statusHeader" }.label).toEqual("Daemon — Unconfigured")
        expect(unconfActions.first { it.id == DaemonTrayMenuAction.ACTION_START }.enabled).toBe(true)
        expect(unconfActions.first { it.id == DaemonTrayMenuAction.ACTION_STOP }.enabled).toBe(false)
        expect(unconfActions.first { it.id == DaemonTrayMenuAction.ACTION_RESTART }.enabled).toBe(false)

        // Blank displayName falls back to daemonId
        supervisor.configure(
            DaemonSpec(
                daemonId = "w7-id-fallback",
                displayName = "",
                executablePath = "/bin/w7-daemon",
                healthCheckIntervalMs = 0L
            )
        )
        expect(tray.resolveTooltip()).toContain("Stopped")
        val configuredMenu = tray.buildContextMenu()
        val headerItem = configuredMenu.children.filterIsInstance<MenuItem>().first()
        expect(headerItem.getLabel()).toEqual("w7-id-fallback — Stopped")
        expect(headerItem.isEnabled).toBe(false)
        expect(headerItem.onClick).toBeNull()

        // Custom checked action in buildContextMenu
        tray.addCustomAction(DaemonTrayMenuAction(id = "checked-act", label = "Verbose", order = 55, checked = true))
        val menuWithChecked = tray.buildContextMenu(DaemonLifecycleState.CRASHED)
        val checkedItem = menuWithChecked.children.filterIsInstance<MenuItem>().first { it.getLabel() == "Verbose" }
        expect(checkedItem.isChecked()).toBe(true)

        // State variants for canStart / canStop / canRestart
        val crashedActions = tray.buildActions(DaemonLifecycleState.CRASHED)
        expect(crashedActions.first { it.id == DaemonTrayMenuAction.ACTION_START }.enabled).toBe(true)
        expect(crashedActions.first { it.id == DaemonTrayMenuAction.ACTION_RESTART }.enabled).toBe(true)
        val stoppingActions = tray.buildActions(DaemonLifecycleState.STOPPING)
        expect(stoppingActions.first { it.id == DaemonTrayMenuAction.ACTION_RESTART }.enabled).toBe(false)

        // Invoke Start, Restart, Stop onClick lambdas from buildActions()
        tray.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_START }.onClick?.invoke()
        expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)
        tray.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_RESTART }.onClick?.invoke()
        expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)
        tray.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_STOP }.onClick?.invoke()
        expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)

        // DaemonCursesSession defaults without ipcBridge
        val session = DaemonCursesSession(supervisor = supervisor)
        expect(session.connectIpc("missing")).toBe(false)
        expect(session.activeRoute).toEqual("dashboard")
        session.dispose()
        supervisor.dispose()
    }

    it("covers DaemonDashboardFragment unbound/live health updates, DaemonLogViewerFragment defaults & scroll, and DaemonSettingsFragment click save", timeoutMs = 10_000L) {
        // Unbound DaemonDashboardFragment
        val unboundDash = DaemonDashboardFragment()
        expect(unboundDash.statusBadge.text).toEqual("Unconfigured")
        unboundDash.startButton.triggerClick()
        unboundDash.stopButton.triggerClick()
        unboundDash.restartButton.triggerClick()
        unboundDash.pauseResumeButton.triggerClick()
        var settingsStartThrew = false
        try {
            unboundDash.openSettingsButton.triggerClick()
        } catch (_: NativeUninitializedException) {
            settingsStartThrew = true
        }
        expect(settingsStartThrew).toBe(true)
        var logsStartThrew = false
        try {
            unboundDash.openLogsButton.triggerClick()
        } catch (_: NativeUninitializedException) {
            logsStartThrew = true
        }
        expect(logsStartThrew).toBe(true)
        unboundDash.applyMetrics(DaemonMetricsSnapshot(daemonId = "x", state = DaemonLifecycleState.CONNECTED_IDLE, pid = null, ipcConnected = false))
        expect(unboundDash.pidLabel.text).toEqual("PID: —")
        expect(unboundDash.ipcStatusLabel.text).toEqual("IPC: Disconnected")
        unboundDash.applyState(DaemonLifecycleState.DEGRADED)
        expect(unboundDash.pauseResumeButton.isEnabled).toBe(true)
        unboundDash.applyState(DaemonLifecycleState.STOPPING)
        expect(unboundDash.restartButton.isEnabled).toBe(false)
        unboundDash.onDestroy()

        // Bound dashboard receiving supervisor onHealthUpdated and onStateChanged with reason
        val spawner = W7DaemonProcessSpawner()
        val supervisor = DaemonSupervisor(processSpawner = spawner)
        supervisor.configure(
            DaemonSpec(
                daemonId = "w7-dash",
                displayName = "",
                executablePath = "/bin/w7",
                healthCheckIntervalMs = 0L
            )
        )
        val boundDash = DaemonDashboardFragment(supervisor)
        supervisor.start()
        supervisor.reportHealth(DaemonHealthSnapshot(state = DaemonLifecycleState.DEGRADED, healthy = false, latencyMs = 22L, message = "High latency"))
        expect(boundDash.healthMessageLabel.text).toContain("High latency")
        supervisor.stop("Manual stop")
        expect(boundDash.healthMessageLabel.text).toEqual("Manual stop")
        boundDash.onDestroy()

        // DaemonLogViewerFragment: default timestampMs, followTail re-enable scroll, matching filter short-circuits
        val viewer = DaemonLogViewerFragment(DaemonLogBuffer(capacity = 8))
        viewer.appendLog(level = DaemonLogLevel.INFO, source = "w7", message = "first line")
        viewer.setSeverityFilter(DaemonLogLevel.TRACE)
        viewer.setSearchFilter("")
        viewer.setFollowTailEnabled(false)
        viewer.setFollowTailEnabled(true)
        expect(viewer.followTail).toBe(true)
        viewer.onDestroy()

        // DaemonSettingsFragment: setSchema default initialValues, saveButton.triggerClick coroutine launch
        val schema = ObjectSchema(
            id = "w7_cfg",
            title = "W7 Settings",
            nodes = listOf(StringFieldSpec(key = "host", label = "Host", defaultValue = "localhost", required = true))
        )
        val settings = DaemonSettingsFragment()
        settings.setSchema(schema)
        settings.schemaForm!!.findField("host")!!.value = "127.0.0.1"
        var savedCount = 0
        settings.onSaved = { savedCount++ }
        settings.saveButton.triggerClick()
        var attempts = 0
        while (savedCount == 0 && attempts < 50) {
            delay(20L)
            attempts++
        }
        expect(savedCount).toEqual(1)
        settings.resetChanges()
        settings.onDestroy()
        supervisor.dispose()
    }

    it("covers DaemonGuiExtension defaults and DaemonGuiServiceWorker non-fragment openMainWindow fallbacks", timeoutMs = 10_000L) {
        DaemonGuiExtension.install()
        DaemonGuiExtension.onBeforeAppPrepare(GenericUiAppDescriptor(appName = ""))
        expect(DaemonGuiExtension.options.daemonDisplayName).toEqual("Daemon")

        DaemonGuiExtension.install(DaemonGuiOptions(daemonId = "w7-worker", daemonDisplayName = "CustomName"))
        DaemonGuiExtension.onBeforeAppPrepare(GenericUiAppDescriptor(appName = "IgnoredName"))
        expect(DaemonGuiExtension.options.daemonDisplayName).toEqual("CustomName")

        ServiceWorkerExtension.installLoopbackRuntimeForTests(
            isSupported = true,
            backendTarget = BackendTarget.Swing
        )
        ServiceWorkerExtension.registerWorkerFactory { DaemonGuiServiceWorker() }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        val worker = ServiceWorkerExtension.activeWorker() as DaemonGuiServiceWorker
        worker.trayManager.refreshTray(worker)
        worker.onStop()

        // Unattached worker with supportsFragmentLaunch = false hits openMainWindow("/dashboard" | "/settings" | "/logs")
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(
            isSupported = false,
            backendTarget = BackendTarget.IOS
        )
        val fallbackWorker = DaemonGuiServiceWorker()
        fallbackWorker.onOpenDashboardRequested()
        fallbackWorker.onOpenSettingsRequested()
        fallbackWorker.onViewLogsRequested()
        fallbackWorker.onStop()
    }
}
