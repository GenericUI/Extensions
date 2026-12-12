package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonExecutableNotFoundException
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessHandle
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessSpawner
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonStartupFailure
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorIpcService
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorListener
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.knode.daemon.DaemonExitCodes
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.yield

private class StartupTestProcessHandle(
    override val pid: Long = 8801L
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
        if (!isAlive && exitListeners.isEmpty()) return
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

private class StartupTestProcessSpawner : DaemonProcessSpawner {
    override val isSupported: Boolean = true
    val handles = mutableListOf<StartupTestProcessHandle>()
    var spawnException: Throwable? = null

    override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        spawnException?.let { throw it }
        return StartupTestProcessHandle(8801L + handles.size).also { handles += it }
    }
}

private class MissingSpecTrackingWorker(
    var failSpecLookup: Boolean = true
) : DaemonGuiServiceWorker() {
    val surfacedFailures = mutableListOf<DaemonStartupFailure>()

    override fun createDaemonSpec(): DaemonSpec {
        if (failSpecLookup) {
            throw DaemonExecutableNotFoundException("Could not find nonexistent-episode-daemon-xyz")
        }
        return DaemonSpec(
            daemonId = "missing-worker-daemon",
            displayName = "Episode Caster Daemon",
            executablePath = "",
            ipcEndpoint = "episode-caster-ipc",
            autoStart = false,
            healthCheckIntervalMs = 0L
        )
    }

    override fun onDaemonStartupError(failure: DaemonStartupFailure) {
        surfacedFailures += failure
        super.onDaemonStartupError(failure)
    }
}

@JestSuite
val daemonStartupErrorAndRetrySuite: JestSuiteNode = jestSuite("DaemonStartupErrorAndRetryTest") {

    beforeEach {
        GenericUI.resetForTests()
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTests()
    }

    afterEach {
        GenericUI.resetForTests()
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTests()
    }

    it("DaemonStartupFailure formatCopyableReport formats all diagnostic sections cleanly", timeoutMs = 10_000L) {
        val full = DaemonStartupFailure(
            daemonId = "caster-daemon",
            displayName = "Episode Caster Daemon",
            stage = "startup-exit",
            summary = "IPC bind failed on startup",
            executablePath = "/app/caster-daemon",
            ipcEndpoint = "caster-daemon-ipc",
            exitCode = DaemonExitCodes.IPC_BIND_FAILED,
            signal = "SIGTERM",
            stackTrace = "IllegalStateException: bind failed\n    at Main.kt:12",
            recentLogs = listOf("[ERROR][stderr] address already in use")
        )
        val report = full.formatCopyableReport()
        expect(report.contains("Daemon: Episode Caster Daemon (caster-daemon)")).toBe(true)
        expect(report.contains("Stage: startup-exit")).toBe(true)
        expect(report.contains("Summary: IPC bind failed on startup")).toBe(true)
        expect(report.contains("Executable: /app/caster-daemon")).toBe(true)
        expect(report.contains("IPC Endpoint: caster-daemon-ipc")).toBe(true)
        expect(report.contains("code=${DaemonExitCodes.IPC_BIND_FAILED}")).toBe(true)
        expect(report.contains(DaemonExitCodes.describe(DaemonExitCodes.IPC_BIND_FAILED))).toBe(true)
        expect(report.contains("signal=SIGTERM")).toBe(true)
        expect(report.contains("Stack Trace:")).toBe(true)
        expect(report.contains("IllegalStateException: bind failed")).toBe(true)
        expect(report.contains("Recent Logs:")).toBe(true)
        expect(report.contains("[ERROR][stderr] address already in use")).toBe(true)

        val minimal = DaemonStartupFailure(
            daemonId = "min-d",
            displayName = "",
            stage = "configure",
            summary = "Missing spec"
        )
        val minReport = minimal.formatCopyableReport()
        expect(minReport.contains("Daemon: min-d (min-d)")).toBe(true)
        expect(minReport.contains("Executable:")).toBe(false)
        expect(minReport.contains("Stack Trace:")).toBe(false)
        expect(minReport.contains("Recent Logs:")).toBe(false)
    }

    it("DaemonSupervisor emits onStartupError across configure, locate, spawn, and startup-exit failure paths", timeoutMs = 15_000L) {
        val spawner = StartupTestProcessSpawner()
        val supervisor = DaemonSupervisor(processSpawner = spawner)
        val failures = mutableListOf<DaemonStartupFailure>()
        supervisor.addListener(object : DaemonSupervisorListener {
            override fun onStartupError(failure: DaemonStartupFailure) {
                failures += failure
            }
        })

        // 1. Missing spec -> stage = "configure"
        expect(supervisor.start()).toEqual(DaemonLifecycleState.UNCONFIGURED)
        expect(failures.size).toEqual(1)
        expect(failures.last().stage).toBe("configure")
        expect(supervisor.lastStartupFailure).toEqual(failures.last())

        // 2. Blank executablePath & launchTarget == null with unreachable IPC -> stage = "locate"
        supervisor.configure(
            DaemonSpec(
                daemonId = "missing-bin",
                displayName = "Missing Binary Daemon",
                executablePath = "",
                ipcEndpoint = "nonexistent-ipc-ep",
                healthCheckIntervalMs = 0L
            )
        )
        expect(supervisor.start()).toEqual(DaemonLifecycleState.UNCONFIGURED)
        expect(failures.size).toEqual(2)
        expect(failures.last().stage).toBe("locate")
        expect(failures.last().daemonId).toBe("missing-bin")
        expect(failures.last().ipcEndpoint).toBe("nonexistent-ipc-ep")

        // 3. processSpawner.spawn throws -> stage = "spawn" with full stackTrace
        spawner.spawnException = DaemonExecutableNotFoundException("Binary missing on disk")
        supervisor.configure(
            DaemonSpec(
                daemonId = "spawn-fail",
                displayName = "Spawn Fail Daemon",
                executablePath = "/missing/daemon",
                ipcEndpoint = "spawn-fail-ipc",
                restartOnCrash = false,
                healthCheckIntervalMs = 0L
            )
        )
        supervisor.start()
        expect(supervisor.state).toEqual(DaemonLifecycleState.CRASHED)
        expect(failures.size).toEqual(3)
        expect(failures.last().stage).toBe("spawn")
        expect(failures.last().stackTrace.contains("DaemonExecutableNotFoundException")).toBe(true)
        expect(failures.last().stackTrace.contains("Binary missing on disk")).toBe(true)
        spawner.spawnException = null

        // 4. Child exits non-zero before becoming RUNNING (waitForWorkload = true) -> stage = "startup-exit" with logs
        supervisor.configure(
            DaemonSpec(
                daemonId = "early-exit",
                displayName = "Early Exit Daemon",
                executablePath = "/bin/early-exit",
                ipcEndpoint = "early-exit-ipc",
                restartOnCrash = true,
                maxRestartAttempts = 3,
                healthCheckIntervalMs = 0L
            )
        )
        supervisor.start(waitForWorkload = true)
        expect(supervisor.state).toEqual(DaemonLifecycleState.CONNECTED_IDLE)
        val earlyHandle = spawner.handles.last()
        earlyHandle.emitStdout("starting init")
        earlyHandle.emitStderr("fatal startup error: bad flag")
        earlyHandle.simulateExit(code = 2)
        expect(failures.size).toEqual(4)
        expect(failures.last().stage).toBe("startup-exit")
        expect(failures.last().exitCode).toEqual(2)
        expect(failures.last().recentLogs.any { it.contains("fatal startup error: bad flag") }).toBe(true)

        // 5. Non-retryable exit codes (IPC_BIND_FAILED, FATAL, ALREADY_RUNNING, CONFIG_ERROR) -> non-retryable CRASHED + startup-exit
        for (code in listOf(
            DaemonExitCodes.CONFIG_ERROR,
            DaemonExitCodes.IPC_BIND_FAILED,
            DaemonExitCodes.FATAL,
            DaemonExitCodes.ALREADY_RUNNING
        )) {
            supervisor.configure(
                DaemonSpec(
                    daemonId = "nonretry-$code",
                    displayName = "NonRetry $code",
                    executablePath = "/bin/nonretry",
                    restartOnCrash = true,
                    maxRestartAttempts = 5,
                    healthCheckIntervalMs = 0L
                )
            )
            supervisor.start()
            val h = spawner.handles.last()
            h.emitStderr("exit-code-$code-stderr")
            h.simulateExit(code = code)
            expect(supervisor.state).toEqual(DaemonLifecycleState.CRASHED)
            expect(failures.last().stage).toBe("startup-exit")
            expect(failures.last().exitCode).toEqual(code)
            expect(failures.last().recentLogs.any { it.contains("exit-code-$code-stderr") }).toBe(true)
        }

        supervisor.dispose()
    }

    it("DaemonSupervisor attachProcessHandle retries IPC connect up to bound and cancels cleanly on stop", timeoutMs = 15_000L) {
        val bridge = DaemonIpcBridge.createInMemory()
        val spawner = StartupTestProcessSpawner()
        val delayGates = mutableListOf<CompletableDeferred<Unit>>()
        val recordedDelays = mutableListOf<Long>()
        val supervisor = DaemonSupervisor(
            processSpawner = spawner,
            ipcBridge = bridge,
            delayProvider = { ms ->
                recordedDelays += ms
                val gate = CompletableDeferred<Unit>()
                delayGates += gate
                gate.await()
            }
        )
        try {
            supervisor.configure(
                DaemonSpec(
                    daemonId = "retry-ipc",
                    displayName = "Retry IPC Daemon",
                    executablePath = "/bin/retry-ipc",
                    ipcEndpoint = "retry-ipc-ep",
                    healthCheckIntervalMs = 0L,
                    restartOnCrash = false
                )
            )

            // Server is NOT started yet when supervisor.start() spawns the process
            supervisor.start()
            expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)
            expect(bridge.isClientConnected).toBe(false)

            // Wait for 3 retry delays of 200ms
            for (i in 0 until 3) {
                while (delayGates.size <= i) {
                    yield()
                }
                expect(recordedDelays[i]).toEqual(200L)
                if (i == 2) {
                    // Start server right before releasing the 3rd delay
                    bridge.serve(DaemonSupervisorIpcService(supervisor))
                    expect(bridge.startServer("retry-ipc-ep")).toBe(true)
                }
                delayGates[i].complete(Unit)
            }

            while (!bridge.isClientConnected) {
                yield()
            }
            expect(bridge.isClientConnected).toBe(true)
            expect(supervisor.metricsSnapshot().ipcConnected).toBe(true)

            // Now verify stopping cancels an active retry loop without hanging
            bridge.disconnectClient()
            bridge.stopServer()
            supervisor.stop("reset for cancel test")
            val prevGateCount = delayGates.size
            supervisor.start()
            while (delayGates.size <= prevGateCount) {
                yield()
            }
            supervisor.stop("cancel retry job")
            expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)
            expect(bridge.isClientConnected).toBe(false)
        } finally {
            delayGates.forEach { if (!it.isCompleted) it.complete(Unit) }
            bridge.close()
            supervisor.dispose()
        }
    }

    it("DaemonStartErrorDialog displays copyable report, updates in-place, handles retry, and reports unavailable clipboard", timeoutMs = 10_000L) {
        val initial = DaemonStartupFailure(
            daemonId = "cast-d",
            displayName = "Caster Daemon",
            stage = "locate",
            summary = "Daemon executable 'cast-d' was not found.",
            executablePath = "cast-d",
            ipcEndpoint = "cast-d-ipc",
            stackTrace = "DaemonExecutableNotFoundException: missing"
        )
        var retryCount = 0
        val dialog = DaemonStartErrorDialog(
            initialFailure = initial,
            onRetry = { retryCount++ }
        )

        expect(dialog.isModal).toBe(false)
        expect(dialog.title).toBe("Failed to Start Caster Daemon")
        expect(dialog.heading.text).toBe("Caster Daemon could not be started (locate)")
        expect(dialog.summaryText.text).toBe("Daemon executable 'cast-d' was not found.")
        expect(dialog.reportArea.isReadOnly).toBe(true)
        expect(dialog.reportArea.rows).toEqual(14)
        expect(dialog.reportArea.value).toBe(initial.formatCopyableReport())
        expect(dialog.getWindowSize().width).toEqual(680)
        expect(dialog.getWindowSize().height).toEqual(460)
        expect(dialog.getMinWindowSize()?.width).toEqual(480)
        expect(dialog.getMinWindowSize()?.height).toEqual(320)
        expect(dialog.retryButton.isVisible).toBe(true)

        // Clipboard unavailable fallback when GenericUI.activeFactory is null
        dialog.copyButton.triggerClick()
        expect(dialog.clipboardStatusText.isVisible).toBe(true)
        expect(dialog.clipboardStatusText.text.contains("Clipboard unavailable")).toBe(true)

        // Update dialog in-place with a new failure
        val updatedFailure = DaemonStartupFailure(
            daemonId = "cast-d",
            displayName = "Caster Daemon",
            stage = "startup-exit",
            summary = "Exited with code 64",
            exitCode = DaemonExitCodes.CONFIG_ERROR,
            recentLogs = listOf("bad config key")
        )
        dialog.update(updatedFailure, onRetry = { retryCount += 10 })
        expect(dialog.heading.text).toBe("Caster Daemon could not be started (startup-exit)")
        expect(dialog.reportArea.value).toBe(updatedFailure.formatCopyableReport())
        expect(dialog.copyButton.text).toBe("Copy Stacktrace")
        expect(dialog.clipboardStatusText.isVisible).toBe(false)

        // Retry button closes and invokes callback
        dialog.retryButton.triggerClick()
        expect(retryCount).toEqual(10)

        // Hiding retry when onRetry is null
        dialog.update(initial, onRetry = null)
        expect(dialog.retryButton.isVisible).toBe(false)
    }

    it("DaemonTrayManager honors onStartRequested/onRestartRequested and DaemonGuiServiceWorker surfaces missing-binary errors cleanly", timeoutMs = 15_000L) {
        val spawner = StartupTestProcessSpawner()
        val supervisor = DaemonSupervisor(processSpawner = spawner)
        supervisor.configure(
            DaemonSpec(
                daemonId = "tray-d",
                displayName = "Tray Daemon",
                executablePath = "/bin/tray-d",
                healthCheckIntervalMs = 0L
            )
        )
        var startHookCalls = 0
        var restartHookCalls = 0
        val tray = DaemonTrayManager(
            supervisor = supervisor,
            onStartRequested = { startHookCalls++ },
            onRestartRequested = { restartHookCalls++ }
        )
        tray.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_START }.onClick.invoke()
        tray.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_RESTART }.onClick.invoke()
        expect(startHookCalls).toEqual(1)
        expect(restartHookCalls).toEqual(1)
        supervisor.dispose()

        // DaemonGuiServiceWorker surfaces missing-binary error while keeping tray metadata intact
        DaemonGuiExtension.install(
            DaemonGuiOptions(
                daemonId = "missing-worker-daemon",
                daemonDisplayName = "Episode Caster Daemon",
                daemonExecutableName = "nonexistent-episode-daemon-xyz",
                ipcEndpointName = "episode-caster-ipc"
            )
        )
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)

        val worker = MissingSpecTrackingWorker(failSpecLookup = true)

        ServiceWorkerExtension.registerWorkerFactory { worker }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

        expect(worker.supervisor.state).toEqual(DaemonLifecycleState.STOPPED)
        expect(worker.supervisor.currentSpec?.displayName).toBe("Episode Caster Daemon")
        expect(worker.trayManager.resolveTooltip()).toBe("Episode Caster Daemon — Stopped")
        expect(worker.surfacedFailures.size).toEqual(1)
        expect(worker.surfacedFailures.single().stage).toBe("locate")
        expect(worker.surfacedFailures.single().stackTrace.contains("DaemonExecutableNotFoundException")).toBe(true)
        expect(worker.supervisor.lastStartupFailure).toEqual(worker.surfacedFailures.single())

        // Clicking Start in tray invokes startOrRetryDaemon() and surfaces failure again while failing
        worker.trayManager.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_START }.onClick.invoke()
        expect(worker.surfacedFailures.size).toEqual(2)

        // Clicking Restart in tray while unlocated delegates to startOrRetryDaemon()
        worker.trayManager.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_RESTART }.onClick.invoke()
        expect(worker.surfacedFailures.size).toEqual(3)

        worker.trayManager.buildActions().first { it.id == DaemonTrayMenuAction.ACTION_QUIT }.onClick.invoke()
        ServiceWorkerExtension.resetForTests()
    }
}
