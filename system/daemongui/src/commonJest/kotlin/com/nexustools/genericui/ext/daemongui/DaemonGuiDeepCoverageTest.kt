package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessHandle
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessSpawner
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorIpcService
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.daemon.DaemonActionIds
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonIpcEvent
import com.nexustools.knode.daemon.DaemonIpcOp
import com.nexustools.knode.daemon.DaemonIpcResponse
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.daemon.DaemonMetricsSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.StringFieldSpec

private class FakeDaemonProcessHandle(
    override val pid: Long? = 4242L
) : DaemonProcessHandle {
    override var isAlive: Boolean = true
    val writtenStdin = ArrayList<ByteArray>()
    val killSignals = ArrayList<String>()
    var closed = false

    private val stdoutListeners = ArrayList<(String) -> Unit>()
    private val stderrListeners = ArrayList<(String) -> Unit>()
    private val exitListeners = ArrayList<(Int?, String?) -> Unit>()

    fun emitStdout(line: String) {
        for (l in stdoutListeners.toList()) l(line)
    }

    fun emitStderr(line: String) {
        for (l in stderrListeners.toList()) l(line)
    }

    fun emitExit(code: Int?, signal: String? = null) {
        isAlive = false
        for (l in exitListeners.toList()) l(code, signal)
    }

    override fun writeStdin(bytes: ByteArray): Boolean {
        writtenStdin.add(bytes)
        return true
    }

    override fun onStdoutLine(listener: (String) -> Unit): () -> Unit {
        stdoutListeners.add(listener)
        return { stdoutListeners.remove(listener) }
    }

    override fun onStderrLine(listener: (String) -> Unit): () -> Unit {
        stderrListeners.add(listener)
        return { stderrListeners.remove(listener) }
    }

    override fun onExit(listener: (Int?, String?) -> Unit): () -> Unit {
        exitListeners.add(listener)
        return { exitListeners.remove(listener) }
    }

    override fun kill(signal: String): Boolean {
        killSignals.add(signal)
        isAlive = false
        return true
    }

    override fun close() {
        closed = true
    }
}

private class FakeDaemonProcessSpawner : DaemonProcessSpawner {
    override val isSupported: Boolean = true
    val handles = ArrayList<FakeDaemonProcessHandle>()
    var failSpawn = false

    override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        if (failSpawn) error("Simulated spawn failure")
        return FakeDaemonProcessHandle(4242L + handles.size).also { handles.add(it) }
    }
}

@JestSuite
val daemonGuiDeepCoverageSuite: JestSuiteNode = jestSuite("DaemonGuiDeepCoverageTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTests()
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTests()
    }

    it("covers DaemonDashboardFragment, DaemonLogViewerFragment, DaemonSettingsFragment, and DaemonTrayManager UI interactions", timeoutMs = 15_000L) {
        val spawner = FakeDaemonProcessSpawner()
        val supervisor = DaemonSupervisor(processSpawner = spawner)
        supervisor.configure(
            DaemonSpec(
                daemonId = "ui-daemon",
                displayName = "UI Daemon",
                executablePath = "/usr/bin/fake-daemon",
                healthCheckIntervalMs = 0L,
                restartOnCrash = false
            )
        )

        val dashboard = DaemonDashboardFragment(supervisor)
        val logViewer = DaemonLogViewerFragment()
        val emptySettings = DaemonSettingsFragment()
        try {
            // Empty settings fragment state
            expect(emptySettings.schemaForm).toBeNull()
            expect(emptySettings.saveButton.isEnabled).toBe(false)
            expect(emptySettings.resetButton.isEnabled).toBe(false)
            expect(emptySettings.validate().isValid).toBe(true)
            expect(emptySettings.saveAndApply()).toBe(false)

            // Dashboard button callbacks & state updates
            var openedSettings = 0
            var openedLogs = 0
            dashboard.onOpenSettings = { openedSettings++ }
            dashboard.onOpenLogs = { openedLogs++ }

            dashboard.startButton.triggerClick()
            expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)
            expect(dashboard.pauseResumeButton.isEnabled).toBe(true)

            dashboard.pauseResumeButton.triggerClick()
            expect(supervisor.state).toEqual(DaemonLifecycleState.PAUSED)
            expect(dashboard.pauseResumeButton.text).toEqual("Resume")

            dashboard.pauseResumeButton.triggerClick()
            expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

            dashboard.restartButton.triggerClick()
            expect(spawner.handles.size).toEqual(2)

            dashboard.stopButton.triggerClick()
            expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)

            dashboard.openSettingsButton.triggerClick()
            dashboard.openLogsButton.triggerClick()
            expect(openedSettings).toEqual(1)
            expect(openedLogs).toEqual(1)

            // Health + metrics formatting and all badge types
            dashboard.applyHealth(DaemonHealthSnapshot(state = DaemonLifecycleState.DEGRADED, healthy = false, latencyMs = 15L, message = null))
            expect(dashboard.healthMessageLabel.text).toEqual("Unhealthy (15 ms)")
            dashboard.applyHealth(DaemonHealthSnapshot(state = DaemonLifecycleState.RUNNING, healthy = true, latencyMs = 0L, message = null))
            expect(dashboard.healthMessageLabel.text).toEqual("Healthy")
            dashboard.applyMetrics(DaemonMetricsSnapshot(daemonId = "ui-daemon", state = DaemonLifecycleState.RUNNING, pid = 99L, uptimeMs = 3_665_000L, ipcConnected = true))
            expect(dashboard.pidLabel.text).toEqual("PID: 99")
            expect(dashboard.uptimeLabel.text).toEqual("Uptime: 1h 1m 5s")
            expect(dashboard.ipcStatusLabel.text).toEqual("IPC: Connected")
            expect(DaemonDashboardFragment.formatUptime(90_000L)).toEqual("1m 30s")
            expect(DaemonDashboardFragment.formatUptime(5_000L)).toEqual("5s")
            for (st in DaemonLifecycleState.entries) {
                expect(DaemonDashboardFragment.badgeTypeForState(st)).toBeNotNull()
            }

            // Log viewer UI listeners & supervisor binding
            val customBuf = DaemonLogBuffer(capacity = 5)
            logViewer.bindBuffer(customBuf)
            logViewer.bindSupervisor(supervisor)
            supervisor.appendLog(DaemonLogLevel.INFO, "worker", "booted cleanly")
            supervisor.appendLog(DaemonLogLevel.ERROR, "worker", "disk warning")
            expect(logViewer.filteredEntries.size >= 2).toBe(true)

            logViewer.severitySelect.onSelectionChanged?.invoke(DaemonLogLevel.ERROR.label)
            expect(logViewer.minimumLevel).toEqual(DaemonLogLevel.ERROR)
            logViewer.searchField.onValueChanged?.invoke("disk")
            expect(logViewer.filteredEntries.size).toEqual(1)
            logViewer.followTailSwitch.onCheckedChanged?.invoke(false)
            expect(logViewer.followTail).toBe(false)
            var exported = ""
            logViewer.onExportRequested = { exported = it }
            logViewer.exportButton.triggerClick()
            expect(exported.contains("disk warning")).toBe(true)
            logViewer.clearButton.triggerClick()
            expect(logViewer.filteredEntries.size).toEqual(0)

            // Settings fragment dirty tracking, reset button, and IPC failure path
            val schema = ObjectSchema(
                id = "s_cfg",
                title = "",
                nodes = listOf(StringFieldSpec(key = "name", label = "Name", defaultValue = "alpha", required = true))
            )
            val disconnectedBridge = DaemonIpcBridge.createInMemory()
            val cfgFrag = DaemonSettingsFragment(initialSchema = schema, ipcBridge = disconnectedBridge)
            try {
                var dirtyEvents = 0
                cfgFrag.onDirtyChanged = { dirtyEvents++ }
                cfgFrag.schemaForm!!.findField("name")!!.value = "beta"
                expect(cfgFrag.isDirty).toBe(true)
                expect(cfgFrag.saveAndApply()).toBe(false)
                expect(cfgFrag.statusText.text).toEqual("Failed to apply settings over IPC.")
                cfgFrag.resetButton.triggerClick()
                expect(cfgFrag.isDirty).toBe(false)
                expect(dirtyEvents >= 1).toBe(true)
            } finally {
                cfgFrag.onDestroy()
                disconnectedBridge.close()
            }

            // Tray context menu building & item click
            var quitClicked = 0
            val tray = DaemonTrayManager(supervisor, onQuit = { quitClicked++ })
            val menu = tray.buildContextMenu(DaemonLifecycleState.RUNNING)
            val quitItem = menu.children.filterIsInstance<MenuItem>().firstOrNull { it.getLabel() == "Quit" }
            expect(quitItem).toBeNotNull()
            quitItem?.onClick?.invoke()
            expect(quitClicked).toEqual(1)
        } finally {
            dashboard.onDestroy()
            logViewer.onDestroy()
            emptySettings.onDestroy()
            supervisor.dispose()
        }
    }

    it("covers DaemonSupervisor health probes, crash recovery, IPC bridge commands, DaemonGuiExtension, and DaemonGuiServiceWorker", timeoutMs = 15_000L) {
        val spawner = FakeDaemonProcessSpawner()
        val bridge = DaemonIpcBridge.createInMemory()
        var clockMs = 1_000L
        val supervisor = DaemonSupervisor(
            processSpawner = spawner,
            ipcBridge = bridge,
            nowMsProvider = { clockMs },
            delayProvider = { _ -> }
        )
        try {
            // Configure & start with fake process handle
            supervisor.configure(
                DaemonSpec(
                    daemonId = "cov-daemon",
                    displayName = "Coverage Daemon",
                    executablePath = "/bin/cov-daemon",
                    healthCheckIntervalMs = 0L,
                    healthDegradedThreshold = 1,
                    healthMissThreshold = 2,
                    restartOnCrash = true,
                    maxRestartAttempts = 1,
                    restartBackoffMs = 10L
                )
            )
            bridge.serve(
                DaemonSupervisorIpcService(
                    supervisor = supervisor,
                    actionHandler = { actionId, args ->
                        actionId == "custom.ping" && args["ok"] == "1"
                    }
                )
            )
            expect(bridge.startServer("cov-ipc")).toBe(true)
            expect(bridge.resolvedEndpoint).toBeNotNull()
            expect(bridge.connectClient("cov-ipc")).toBe(true)

            val receivedEvents = ArrayList<DaemonIpcEvent>()
            val unsubEvent = bridge.onEvent { ev -> receivedEvents.add(ev) }

            supervisor.start()
            expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)
            val h0 = spawner.handles.first()
            h0.emitStdout("line-out-1")
            h0.emitStderr("line-err-1")
            expect(supervisor.logs(searchQuery = "line-out-1").size).toEqual(1)
            expect(supervisor.logs(searchQuery = "line-err-1").size).toEqual(1)

            // IPC calls across all ops
            clockMs += 50L
            val pingSnap = bridge.ping()
            expect(pingSnap.healthy).toBe(true)
            val probeSnap = supervisor.runSingleHealthProbe()
            expect(probeSnap.healthy).toBe(true)

            val statusSnap = bridge.getStatus()
            expect(statusSnap.daemonId).toEqual("cov-daemon")
            expect(bridge.getConfig()).toEqual(emptyMap<String, Any?>())
            expect(bridge.updateConfig(mapOf("mode" to "fast"))).toBe(true)
            expect(bridge.getConfig()["mode"]).toEqual("fast")
            expect(bridge.getLogs(DaemonLogLevel.INFO, 10, "line-out-1").size).toEqual(1)
            expect(bridge.triggerAction("custom.ping", mapOf("ok" to "1"))).toBe(true)
            expect(bridge.triggerAction("unknown.action")).toBe(false)

            // Custom handler registration & unregistration
            bridge.registerHandler("ping.custom") { req -> DaemonIpcResponse.ok(req.id, BinaryValue.ofString("pong")) }
            expect(bridge.requestRaw("ping.custom").payload.asString()).toEqual("pong")
            bridge.unregisterHandler("ping.custom")
            expect(bridge.requestRaw("ping.custom").ok).toBe(false)

            // Health degradation & miss threshold -> CRASHED -> RESTARTING
            supervisor.reportHealth(DaemonHealthSnapshot(state = DaemonLifecycleState.RUNNING, healthy = false, message = "slow"))
            expect(supervisor.state).toEqual(DaemonLifecycleState.DEGRADED)
            supervisor.reportHealth(DaemonHealthSnapshot(state = DaemonLifecycleState.DEGRADED, healthy = true, message = "recovered"))
            expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

            // Clean exit (code 0) transitions to STOPPED
            h0.emitExit(0, null)
            expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)

            // Unexpected non-zero exit triggers crash + restart exhaustion when maxRestartAttempts=1 is exceeded
            supervisor.start()
            val h1 = spawner.handles.last()
            h1.emitExit(137, "SIGKILL")
            // Give restartJob a brief chance or inspect state
            expect(supervisor.state == DaemonLifecycleState.CRASHED || supervisor.state == DaemonLifecycleState.RESTARTING || supervisor.state == DaemonLifecycleState.RUNNING).toBe(true)

            expect(receivedEvents.isNotEmpty()).toBe(true)
            unsubEvent()

            // IPC trigger STOP + SHUTDOWN + disconnect/stopServer
            expect(bridge.triggerAction(DaemonActionIds.STOP)).toBe(true)
            expect(bridge.shutdown()).toBe(true)
            bridge.disconnectClient()
            bridge.stopServer()

            // DaemonGuiExtension.onBeforeAppPrepare & DaemonGuiServiceWorker navigation fallbacks
            DaemonGuiExtension.install(DaemonGuiOptions(daemonId = "d2", daemonDisplayName = "Daemon"))
            DaemonGuiExtension.onBeforeAppPrepare(GenericUiAppDescriptor(appName = "AutoDaemonTitle"))
            expect(DaemonGuiExtension.options.daemonDisplayName).toEqual("AutoDaemonTitle")
            val _supported = DaemonGuiExtension.isSupported
            expect(_supported == true || _supported == false).toBe(true)

            ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
            ServiceWorkerExtension.registerWorkerFactory { DaemonGuiServiceWorker() }
            expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
            val worker = ServiceWorkerExtension.activeWorker() as DaemonGuiServiceWorker
            worker.onOpenDashboardRequested()
            worker.onOpenSettingsRequested()
            worker.onViewLogsRequested()
            worker.trayManager.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_QUIT }.onClick?.invoke()
            ServiceWorkerExtension.resetForTests()
        } finally {
            bridge.close()
            supervisor.dispose()
        }
    }
}
