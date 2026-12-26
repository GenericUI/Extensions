package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessHandle
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessSpawner
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonIpcService
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.daemon.DaemonMetricsSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private class RelayTestProcessHandle(
    override val pid: Long = 9100L
) : DaemonProcessHandle {
    override var isAlive: Boolean = true
    private val stdoutListeners = mutableListOf<(String) -> Unit>()
    private val stderrListeners = mutableListOf<(String) -> Unit>()
    private val exitListeners = mutableListOf<(Int?, String?) -> Unit>()

    override fun writeStdin(bytes: ByteArray): Boolean = isAlive

    override fun onStdoutLine(listener: (String) -> Unit): () -> Unit {
        stdoutListeners += listener
        return { stdoutListeners.remove(listener) }
    }

    override fun onStderrLine(listener: (String) -> Unit): () -> Unit {
        stderrListeners += listener
        return { stderrListeners.remove(listener) }
    }

    override fun onExit(listener: (Int?, String?) -> Unit): () -> Unit {
        exitListeners += listener
        return { exitListeners.remove(listener) }
    }

    fun emitStdout(line: String) {
        stdoutListeners.toList().forEach { it(line) }
    }

    fun emitStderr(line: String) {
        stderrListeners.toList().forEach { it(line) }
    }

    fun simulateExit(code: Int?, signal: String? = null) {
        isAlive = false
        exitListeners.toList().forEach { it(code, signal) }
    }

    override fun kill(signal: String): Boolean {
        isAlive = false
        return true
    }

    override fun close() {
        stdoutListeners.clear()
        stderrListeners.clear()
        exitListeners.clear()
    }
}

private class RelayTestProcessSpawner : DaemonProcessSpawner {
    override val isSupported: Boolean = true
    val handles = mutableListOf<RelayTestProcessHandle>()

    override fun spawn(spec: DaemonSpec): DaemonProcessHandle =
        RelayTestProcessHandle(9100L + handles.size).also { handles += it }
}

private class FakeRemoteDaemonIpcService(
    val remoteBuffer: DaemonLogBuffer = DaemonLogBuffer()
) : DaemonIpcService {
    var getLogsCalls: Int = 0
    var lastRequestedLimit: Int = 0

    override suspend fun health(): DaemonHealthSnapshot = DaemonHealthSnapshot(
        state = DaemonLifecycleState.RUNNING,
        healthy = true,
        message = "OK"
    )

    override suspend fun metrics(): DaemonMetricsSnapshot = DaemonMetricsSnapshot(
        daemonId = "remote-daemon",
        state = DaemonLifecycleState.RUNNING,
        ipcConnected = true
    )

    override suspend fun logs(
        minimumLevel: DaemonLogLevel,
        searchQuery: String,
        limit: Int
    ): List<DaemonLogEntry> {
        getLogsCalls++
        lastRequestedLimit = limit
        return remoteBuffer.filter(minimumLevel = minimumLevel, searchQuery = searchQuery).takeLast(limit)
    }

    override suspend fun getConfig(): Map<String, Any?> = emptyMap()
    override suspend fun updateConfig(values: Map<String, Any?>): Boolean = true
    override suspend fun triggerAction(actionId: String, payload: BinaryValue): Boolean = true
    override suspend fun shutdown(gracefulTimeoutMs: Long): Boolean = true
}

private class CustomAppLogsFragment : Fragment()
private class CustomAppDashboardFragment : Fragment()

@JestSuite
val daemonLogRelayAndViewerSuite: JestSuiteNode = jestSuite("DaemonLogRelayAndViewerTest") {

    beforeEach {
        GenericUI.resetForTests()
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTesting()
    }

    afterEach {
        GenericUI.resetForTests()
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTesting()
    }

    it("DaemonSupervisor ingests IPC EVENT_LOG, backfills via GET_LOGS afterSequence, deduplicates sequences, and suppresses duplicate stdout", timeoutMs = 15_000L) {
        val spawner = RelayTestProcessSpawner()
        val bridge = DaemonIpcBridge.createInMemory()
        val remoteService = FakeRemoteDaemonIpcService()
        bridge.serve(remoteService)
        expect(bridge.startServer("relay-ep")).toBe(true)

        // Seed remote daemon logs prior to supervisor connect
        remoteService.remoteBuffer.appendEntry(
            DaemonLogEntry(
                sequence = 1L,
                timestampMs = 100L,
                level = DaemonLogLevel.INFO,
                source = "HTTP",
                message = "remote boot 1",
                scopes = listOf("HTTP"),
                rawScopes = listOf("cyan:HTTP")
            )
        )
        remoteService.remoteBuffer.appendEntry(
            DaemonLogEntry(
                sequence = 2L,
                timestampMs = 200L,
                level = DaemonLogLevel.WARN,
                source = "Cache",
                message = "remote cache warm",
                scopes = listOf("Cache"),
                rawScopes = listOf("Cache")
            )
        )

        val supervisor = DaemonSupervisor(
            processSpawner = spawner,
            ipcBridge = bridge,
            delayProvider = { _ -> }
        )
        try {
            supervisor.configure(
                DaemonSpec(
                    daemonId = "relay-d",
                    displayName = "Relay Daemon",
                    executablePath = "/bin/relay-d",
                    ipcEndpoint = "relay-ep",
                    healthCheckIntervalMs = 0L,
                    restartOnCrash = false,
                    captureStdoutWhenIpcLogsActive = false
                )
            )
            supervisor.start()
            val handle = spawner.handles.single()

            // Before any IPC logs arrive, raw stdout is captured
            handle.emitStdout("pre-ipc stdout line")
            expect(supervisor.logs(searchQuery = "pre-ipc stdout line").size).toEqual(1)

            // Wait for async connect + GET_LOGS backfill to ingest seq 1..2
            var attempts = 0
            while (supervisor.logs.snapshot().none { it.sequence == 2L && it.message == "remote cache warm" } && attempts < 100) {
                delay(15L)
                attempts++
            }
            expect(supervisor.logs(searchQuery = "remote boot 1").size).toEqual(1)
            expect(supervisor.logs(searchQuery = "remote cache warm").size).toEqual(1)

            // Once structured IPC logs have been received, duplicate raw stdout is suppressed while stderr stays active
            handle.emitStdout("suppressed duplicate stdout")
            handle.emitStderr("stderr stays visible")
            expect(supervisor.logs(searchQuery = "suppressed duplicate stdout").size).toEqual(0)
            expect(supervisor.logs(searchQuery = "stderr stays visible").size).toEqual(1)

            // Deduplicate older/equal sequences and accept newer live EVENT_LOG
            expect(
                supervisor.ingestRemoteLog(
                    DaemonLogEntry(sequence = 2L, timestampMs = 200L, level = DaemonLogLevel.WARN, source = "Cache", message = "dup-2")
                )
            ).toBe(false)
            expect(
                bridge.publishLog(
                    DaemonLogEntry(
                        sequence = 3L,
                        timestampMs = 300L,
                        level = DaemonLogLevel.FATAL,
                        source = "Engine",
                        message = "live ipc fatal event",
                        scopes = listOf("Engine")
                    )
                )
            ).toBe(true)
            expect(supervisor.logs(minimumLevel = DaemonLogLevel.FATAL).single().message).toBe("live ipc fatal event")

            // Incremental syncIpcLogs() only pulls entries > lastRemoteLogSequence (3)
            remoteService.remoteBuffer.appendEntry(
                DaemonLogEntry(sequence = 3L, timestampMs = 300L, level = DaemonLogLevel.FATAL, source = "Engine", message = "live ipc fatal event")
            )
            remoteService.remoteBuffer.appendEntry(
                DaemonLogEntry(sequence = 4L, timestampMs = 400L, level = DaemonLogLevel.ERROR, source = "Engine", message = "backfill delta 4")
            )
            supervisor.syncIpcLogs()
            attempts = 0
            while (supervisor.logs(searchQuery = "backfill delta 4").isEmpty() && attempts < 100) {
                delay(15L)
                attempts++
            }
            expect(supervisor.logs(searchQuery = "backfill delta 4").size).toEqual(1)
            expect(supervisor.logs(searchQuery = "live ipc fatal event").size).toEqual(1)

            // Clean exit resets hasReceivedIpcLogs; next start with captureStdoutWhenIpcLogsActive=true keeps stdout
            handle.simulateExit(0)
            expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)
            supervisor.configure(
                DaemonSpec(
                    daemonId = "relay-d",
                    displayName = "Relay Daemon",
                    executablePath = "/bin/relay-d",
                    ipcEndpoint = "relay-ep",
                    healthCheckIntervalMs = 0L,
                    captureStdoutWhenIpcLogsActive = true
                )
            )
            supervisor.start()
            val secondHandle = spawner.handles.last()
            expect(
                supervisor.ingestRemoteLog(
                    DaemonLogEntry(sequence = 1L, timestampMs = 500L, level = DaemonLogLevel.INFO, source = "Engine", message = "restarted seq 1")
                )
            ).toBe(true)
            secondHandle.emitStdout("kept stdout when flag true")
            expect(supervisor.logs(searchQuery = "kept stdout when flag true").size).toEqual(1)
        } finally {
            supervisor.dispose()
            bridge.close()
        }
    }

    it("DaemonSupervisor attachToRunningIpc and DaemonCursesSession connectIpc backfill and stream remote logs", timeoutMs = 15_000L) {
        val bridge = DaemonIpcBridge.createInMemory()
        val remoteService = FakeRemoteDaemonIpcService()
        remoteService.remoteBuffer.appendEntry(
            DaemonLogEntry(sequence = 10L, timestampMs = 1_000L, level = DaemonLogLevel.INFO, source = "CursesRemote", message = "historical curses log")
        )
        bridge.serve(remoteService)
        expect(bridge.startServer("curses-live-ep")).toBe(true)

        val supervisor = DaemonSupervisor()
        supervisor.configure(DaemonSpec(daemonId = "curses-live", displayName = "Curses Live", healthCheckIntervalMs = 0L))
        val session = DaemonCursesSession(supervisor = supervisor, ipcBridge = bridge)
        try {
            expect(session.connectIpc("curses-live-ep")).toBe(true)
            expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

            var attempts = 0
            while (session.logViewerFragment.filteredEntries.none { it.message == "historical curses log" } && attempts < 100) {
                delay(15L)
                attempts++
            }
            expect(session.logViewerFragment.filteredEntries.any { it.message == "historical curses log" }).toBe(true)

            bridge.publishLog(
                DaemonLogEntry(sequence = 11L, timestampMs = 1_100L, level = DaemonLogLevel.WARN, source = "CursesRemote", message = "streamed curses log")
            )
            expect(session.logViewerFragment.filteredEntries.any { it.message == "streamed curses log" }).toBe(true)
        } finally {
            session.dispose()
            supervisor.dispose()
            bridge.close()
        }
    }

    it("DaemonLogStreamController connects standalone IPC, backfills, deduplicates, reconnects, clears, and respects ownBridge on dispose", timeoutMs = 15_000L) {
        val remoteService = FakeRemoteDaemonIpcService()
        remoteService.remoteBuffer.appendEntry(
            DaemonLogEntry(sequence = 1L, timestampMs = 10L, level = DaemonLogLevel.DEBUG, source = "Worker", message = "initial-1", scopes = listOf("Worker"))
        )
        val unownedBridge = DaemonIpcBridge.createInMemory()
        unownedBridge.serve(remoteService)
        expect(unownedBridge.startServer("ctrl-ep-1")).toBe(true)

        var updateCount = 0
        val controller = DaemonLogStreamController(DaemonLogBuffer(capacity = 50)) {
            updateCount++
        }
        try {
            controller.bindIpcBridge(unownedBridge, endpointName = "ctrl-ep-1", ownBridge = false)
            var attempts = 0
            while ((controller.connectionStatus != DaemonLogStreamController.STATUS_CONNECTED || controller.buffer.size < 1) && attempts < 100) {
                delay(15L)
                attempts++
            }
            expect(controller.connectionStatus).toBe(DaemonLogStreamController.STATUS_CONNECTED)
            expect(controller.buffer.snapshot().single().message).toBe("initial-1")

            // Duplicate sequence 1 ignored; sequence 2 accepted via live EVENT_LOG
            unownedBridge.publishLog(DaemonLogEntry(sequence = 1L, timestampMs = 10L, level = DaemonLogLevel.DEBUG, source = "Worker", message = "dup-1"))
            unownedBridge.publishLog(DaemonLogEntry(sequence = 2L, timestampMs = 20L, level = DaemonLogLevel.ERROR, source = "Worker", message = "live-2"))
            expect(controller.buffer.size).toEqual(2)

            // Reconnect backfills newer remote entry
            remoteService.remoteBuffer.appendEntry(
                DaemonLogEntry(sequence = 3L, timestampMs = 30L, level = DaemonLogLevel.INFO, source = "Worker", message = "delta-3")
            )
            controller.reconnect()
            attempts = 0
            while (controller.buffer.size < 3 && attempts < 100) {
                delay(15L)
                attempts++
            }
            expect(controller.buffer.size).toEqual(3)

            controller.clear()
            expect(controller.buffer.size).toEqual(0)
            expect(updateCount > 0).toBe(true)
        } finally {
            controller.dispose()
        }
        // ownBridge = false must keep unownedBridge running
        expect(unownedBridge.isServerRunning).toBe(true)
        unownedBridge.close()

        // ownBridge = true must close ownedBridge on dispose
        val ownedBridge = DaemonIpcBridge.createInMemory()
        ownedBridge.serve(FakeRemoteDaemonIpcService())
        expect(ownedBridge.startServer("ctrl-ep-owned")).toBe(true)
        val ownedController = DaemonLogStreamController()
        ownedController.bindIpcBridge(ownedBridge, endpointName = "ctrl-ep-owned", ownBridge = true)
        var attempts = 0
        while (!ownedBridge.isClientConnected && attempts < 100) {
            delay(15L)
            attempts++
        }
        ownedController.dispose()
        expect(ownedController.isDisposed).toBe(true)
        expect(ownedBridge.isServerRunning).toBe(false)
    }

    it("DaemonLogViewerFragment supports FATAL and scope filters, per-level CSS classes, copy fallback, and onStart auto-binding", timeoutMs = 15_000L) {
        val viewer = DaemonLogViewerFragment(DaemonLogBuffer(capacity = 20))
        expect(viewer.severitySelect.options.any { it.value == DaemonLogLevel.FATAL.name }).toBe(true)

        viewer.appendLog(DaemonLogLevel.INFO, "HTTP", "request ok", 10L)
        viewer.appendLog(DaemonLogLevel.ERROR, "SQL", "query failed", 20L)
        viewer.appendLog(DaemonLogLevel.FATAL, "Kernel", "panic abort", 30L)

        // Verify per-level row style classes in LazyList
        expect(viewer.logList.loadedItemCount).toEqual(3)
        val rows = viewer.logList.children.filterIsInstance<Text>()
        expect(rows.size).toEqual(3)
        expect(rows[0].hasClass("gui-daemon-log-row")).toBe(true)
        expect(rows[0].hasClass("gui-daemon-log-level-info")).toBe(true)
        expect(rows[2].hasClass("gui-daemon-log-level-fatal")).toBe(true)

        // Scope filtering + exportFilteredLogs
        viewer.setScopeFilter("SQL")
        expect(viewer.scopeQuery).toBe("SQL")
        expect(viewer.filteredEntries.size).toEqual(1)
        expect(viewer.filteredEntries.single().source).toBe("SQL")
        expect(viewer.exportFilteredLogs().contains("query failed")).toBe(true)
        expect(viewer.exportFilteredLogs().contains("panic abort")).toBe(false)

        // FATAL severity filtering
        viewer.setScopeFilter("")
        viewer.setSeverityFilter(DaemonLogLevel.FATAL)
        expect(viewer.filteredEntries.size).toEqual(1)
        expect(viewer.filteredEntries.single().level).toEqual(DaemonLogLevel.FATAL)

        // Clipboard unavailable fallback when GenericUI is uninitialized
        viewer.copyButton.triggerClick()
        expect(viewer.connectionStatusLabel.text).toBe("Clipboard unavailable")
        viewer.onDestroy()

        // onStart() auto-binds to DaemonGuiExtension.activeSupervisor when present
        val supervisor = DaemonSupervisor()
        supervisor.appendLog(DaemonLogLevel.WARN, "Supervisor", "auto-bound log line")
        DaemonGuiExtension.activeSupervisor = supervisor
        val autoSupViewer = DaemonLogViewerFragment()
        autoSupViewer.onStart()
        expect(autoSupViewer.connectionStatusLabel.text).toBe(DaemonLogStreamController.STATUS_SUPERVISOR)
        expect(autoSupViewer.filteredEntries.any { it.message == "auto-bound log line" }).toBe(true)
        autoSupViewer.onDestroy()
        supervisor.dispose()

        // onStart() falls back to owned IPC bridge when activeSupervisor is null and ipcEndpointName is set
        DaemonGuiExtension.activeSupervisor = null
        DaemonGuiExtension.install(DaemonGuiOptions(daemonId = "auto-ipc", ipcEndpointName = "nonexistent-log-viewer-ep"))
        val autoIpcViewer = DaemonLogViewerFragment()
        autoIpcViewer.onStart()
        expect(autoIpcViewer.connectionStatusLabel.text == DaemonLogStreamController.STATUS_CONNECTING || autoIpcViewer.connectionStatusLabel.text == DaemonLogStreamController.STATUS_DISCONNECTED).toBe(true)
        autoIpcViewer.onDestroy()
    }

    it("DaemonGuiExtension registers default logs/dashboard routes without overriding custom app routes, and DaemonGuiServiceWorker tracks activeSupervisor/activeIpcBridge", timeoutMs = 15_000L) {
        // Default registration when absent
        DaemonGuiExtension.install(DaemonGuiOptions(daemonId = "def-ext"))
        expect(FragmentRegistry.resolveFragmentClass("/logs")).toEqual(DaemonLogViewerFragment::class)
        expect(FragmentRegistry.resolveFragmentClass("/dashboard")).toEqual(DaemonDashboardFragment::class)
        DaemonGuiExtension.resetForTesting()
        expect(FragmentRegistry.resolveFragmentClass("/logs")).toBeNull()
        expect(FragmentRegistry.resolveFragmentClass("/dashboard")).toBeNull()

        // Custom consumer app registrations are preserved without conflict
        FragmentRegistry.register(CustomAppLogsFragment::class, fragmentId = "custom_logs", route = "logs") { _ -> CustomAppLogsFragment() }
        FragmentRegistry.register(CustomAppDashboardFragment::class, fragmentId = "custom_dash", route = "dashboard") { _ -> CustomAppDashboardFragment() }
        DaemonGuiExtension.install(DaemonGuiOptions(daemonId = "custom-ext"))
        expect(FragmentRegistry.resolveFragmentClass("/logs")).toEqual(CustomAppLogsFragment::class)
        expect(FragmentRegistry.resolveFragmentClass("/dashboard")).toEqual(CustomAppDashboardFragment::class)
        FragmentRegistry.clear()
        DaemonGuiExtension.resetForTesting()

        // DaemonGuiServiceWorker sets and clears activeSupervisor & activeIpcBridge
        DaemonGuiExtension.install(DaemonGuiOptions(daemonId = "worker-active", ipcEndpointName = "worker-active-ep"))
        ServiceWorkerExtension.installLoopbackRuntime(isSupported = true, backendTarget = BackendTarget.Swing)
        val worker = DaemonGuiServiceWorker()
        ServiceWorkerExtension.registerWorkerFactory { worker }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(DaemonGuiExtension.activeSupervisor === worker.supervisor).toBe(true)
        expect(DaemonGuiExtension.activeIpcBridge === worker.ipcBridge).toBe(true)
        worker.onStop()
        expect(DaemonGuiExtension.activeSupervisor).toBeNull()
        expect(DaemonGuiExtension.activeIpcBridge).toBeNull()
    }
}
