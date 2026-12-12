package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.daemon.DaemonExitCodes
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonLaunchContract
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.runtime.KNodeProcess
import kotlinx.coroutines.CompletableDeferred

private fun makeTestSpec(
    maxRestartAttempts: Int = 2,
    restartBackoffMs: Long = 100L,
    healthDegradedThreshold: Int = 1,
    healthMissThreshold: Int = 2,
    autoStart: Boolean = true,
    runtimeDir: String = ""
): DaemonSpec = DaemonSpec(
    daemonId = "test-daemon",
    displayName = "Test Daemon",
    executablePath = "/usr/local/bin/test-daemon",
    args = listOf("--foreground"),
    runtimeDir = runtimeDir,
    ipcEndpoint = "test-daemon-ipc",
    autoStart = autoStart,
    restartOnCrash = true,
    maxRestartAttempts = maxRestartAttempts,
    restartBackoffMs = restartBackoffMs,
    maxRestartBackoffMs = 5_000L,
    healthCheckIntervalMs = 0L,
    healthDegradedThreshold = healthDegradedThreshold,
    healthMissThreshold = healthMissThreshold,
    shutdownGraceMs = 200L,
    trayTooltip = "Test Daemon"
)

private class FakeDaemonProcessHandle(
    override val pid: Long
) : DaemonProcessHandle {
    var alive: Boolean = true
    var killCalls: Int = 0
    var lastSignal: String? = null
    private val stdoutListeners = mutableListOf<(String) -> Unit>()
    private val stderrListeners = mutableListOf<(String) -> Unit>()
    private val exitListeners = mutableListOf<(Int?, String?) -> Unit>()

    override val isAlive: Boolean
        get() = alive

    override fun writeStdin(bytes: ByteArray): Boolean = alive

    override fun onStdoutLine(listener: (String) -> Unit): () -> Unit {
        stdoutListeners += listener
        return { stdoutListeners.remove(listener) }
    }

    override fun onStderrLine(listener: (String) -> Unit): () -> Unit {
        stderrListeners += listener
        return { stderrListeners.remove(listener) }
    }

    override fun onExit(listener: (exitCode: Int?, signal: String?) -> Unit): () -> Unit {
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
        if (!alive && exitListeners.isEmpty()) return
        alive = false
        exitListeners.toList().forEach { it(code, signal) }
    }

    override fun kill(signal: String): Boolean {
        killCalls++
        lastSignal = signal
        return true
    }

    override fun close() {
        stdoutListeners.clear()
        stderrListeners.clear()
        exitListeners.clear()
    }
}

private class FakeDaemonProcessSpawner : DaemonProcessSpawner {
    override val isSupported: Boolean = true
    val spawnedHandles = mutableListOf<FakeDaemonProcessHandle>()
    val spawnedSpecs = mutableListOf<DaemonSpec>()
    var nextPid: Long = 1001L
    var failSpawn: Boolean = false

    override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        if (failSpawn) {
            throw IllegalStateException("Simulated spawn failure")
        }
        spawnedSpecs += spec
        return FakeDaemonProcessHandle(nextPid++).also {
            spawnedHandles += it
        }
    }
}

@JestSuite
val daemonSupervisorLifecycleSuite: JestSuiteNode = jestSuite("DaemonSupervisorLifecycleTest") {

    it("covers all 11 DaemonLifecycleState transitions across start, connect, pause, degrade, crash, restart, and graceful stop", timeoutMs = 10_000L) {
        expect(DaemonLifecycleState.entries.size).toEqual(11)

        var nowMs = 1_000L
        val recordedDelays = mutableListOf<Long>()
        val restartGates = mutableListOf<CompletableDeferred<Unit>>()
        val spawner = FakeDaemonProcessSpawner()
        val observedStates = mutableListOf<DaemonLifecycleState>()
        val crashNotifications = mutableListOf<Triple<Int, Boolean, String?>>()

        val supervisor = DaemonSupervisor(
            processSpawner = spawner,
            nowMsProvider = { nowMs },
            delayProvider = { ms ->
                recordedDelays += ms
                val gate = CompletableDeferred<Unit>()
                restartGates += gate
                gate.await()
            }
        )

        expect(supervisor.state).toEqual(DaemonLifecycleState.UNCONFIGURED)
        observedStates += supervisor.state

        supervisor.addListener(object : DaemonSupervisorListener {
            override fun onStateChanged(
                previous: DaemonLifecycleState,
                current: DaemonLifecycleState,
                reason: String?
            ) {
                observedStates += current
            }

            override fun onCrashDetected(
                exitCode: Int?,
                signal: String?,
                attempt: Int,
                willRestart: Boolean
            ) {
                crashNotifications += Triple(attempt, willRestart, signal)
            }
        })

        // 1. UNCONFIGURED -> INITIALIZING -> STOPPED
        supervisor.configure(
            makeTestSpec(
                maxRestartAttempts = 2,
                restartBackoffMs = 150L,
                healthDegradedThreshold = 1,
                healthMissThreshold = 2
            )
        )
        expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)

        // 2. STOPPED -> INITIALIZING -> STARTING -> CONNECTED_IDLE (waitForWorkload=true)
        supervisor.start(waitForWorkload = true)
        expect(supervisor.state).toEqual(DaemonLifecycleState.CONNECTED_IDLE)
        expect(spawner.spawnedHandles.size).toEqual(1)
        val firstHandle = spawner.spawnedHandles[0]

        // stdout/stderr ingestion into bounded ring buffer
        firstHandle.emitStdout("daemon listening on local ipc")
        firstHandle.emitStderr("non-fatal warning line")
        expect(supervisor.logs.size).toBeGreaterThanOrEqual(2)

        // 3. CONNECTED_IDLE -> RUNNING via healthy reportHealth
        supervisor.reportHealth(
            DaemonHealthSnapshot(
                state = DaemonLifecycleState.RUNNING,
                healthy = true,
                pid = firstHandle.pid,
                message = "Work active"
            )
        )
        expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

        // 4. RUNNING -> PAUSED -> RUNNING
        supervisor.pause("User pause")
        expect(supervisor.state).toEqual(DaemonLifecycleState.PAUSED)
        supervisor.resume("User resume")
        expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

        // 5. RUNNING -> DEGRADED via missed health check (threshold = 1), then recovery back to RUNNING
        nowMs += 5_000L
        supervisor.reportHealth(
            DaemonHealthSnapshot(
                state = DaemonLifecycleState.DEGRADED,
                healthy = false,
                pid = firstHandle.pid,
                message = "Health check timeout #1"
            )
        )
        expect(supervisor.state).toEqual(DaemonLifecycleState.DEGRADED)

        supervisor.reportHealth(
            DaemonHealthSnapshot(
                state = DaemonLifecycleState.RUNNING,
                healthy = true,
                pid = firstHandle.pid,
                message = "Recovered"
            )
        )
        expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

        // 6. Unexpected process exit -> CRASHED -> RESTARTING (exponential backoff 150ms, 300ms) -> STARTING -> RUNNING
        firstHandle.simulateExit(code = 139, signal = "SIGSEGV")
        expect(supervisor.state).toEqual(DaemonLifecycleState.RESTARTING)
        expect(supervisor.metricsSnapshot().consecutiveCrashCount).toEqual(1)
        expect(supervisor.computeRestartDelayMs(1)).toEqual(150L)
        expect(supervisor.computeRestartDelayMs(2)).toEqual(300L)

        while (restartGates.size < 1) {
            kotlinx.coroutines.yield()
        }
        expect(recordedDelays[0]).toEqual(150L)
        restartGates[0].complete(Unit)
        while (spawner.spawnedHandles.size < 2 || supervisor.state != DaemonLifecycleState.RUNNING) {
            kotlinx.coroutines.yield()
        }
        expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

        // 7. Graceful stop: RUNNING -> STOPPING -> STOPPED
        val secondHandle = spawner.spawnedHandles[1]
        supervisor.stop("Shutdown test")
        expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)
        expect(secondHandle.killCalls).toEqual(1)

        // 8. Manual restart & crash retry exhaustion -> terminal CRASHED
        supervisor.restart("Testing retry exhaustion")
        expect(spawner.spawnedHandles.size).toEqual(3)
        val thirdHandle = spawner.spawnedHandles[2]

        thirdHandle.simulateExit(code = 1)
        expect(supervisor.state).toEqual(DaemonLifecycleState.RESTARTING)
        while (restartGates.size < 2) {
            kotlinx.coroutines.yield()
        }
        expect(recordedDelays[1]).toEqual(150L)
        restartGates[1].complete(Unit)
        while (spawner.spawnedHandles.size < 4 || supervisor.state != DaemonLifecycleState.RUNNING) {
            kotlinx.coroutines.yield()
        }

        val fourthHandle = spawner.spawnedHandles[3]
        fourthHandle.simulateExit(code = 1)
        expect(supervisor.state).toEqual(DaemonLifecycleState.RESTARTING)
        while (restartGates.size < 3) {
            kotlinx.coroutines.yield()
        }
        expect(recordedDelays[2]).toEqual(300L)
        restartGates[2].complete(Unit)
        while (spawner.spawnedHandles.size < 5 || supervisor.state != DaemonLifecycleState.RUNNING) {
            kotlinx.coroutines.yield()
        }

        val fifthHandle = spawner.spawnedHandles[4]
        fifthHandle.simulateExit(code = 1)
        expect(supervisor.state).toEqual(DaemonLifecycleState.CRASHED)
        expect(crashNotifications.last().second).toBe(false)

        expect(observedStates.toSet()).toEqual(DaemonLifecycleState.entries.toSet())
        supervisor.dispose()
    }

    it("passes DaemonLaunchContract args and ENV_SUPERVISED and maps DaemonExitCodes", timeoutMs = 5_000L) {
        val spawner = FakeDaemonProcessSpawner()
        val supervisor = DaemonSupervisor(processSpawner = spawner)
        val reasons = mutableListOf<String?>()
        supervisor.addListener(object : DaemonSupervisorListener {
            override fun onStateChanged(previous: DaemonLifecycleState, current: DaemonLifecycleState, reason: String?) {
                reasons += reason
            }
        })

        supervisor.configure(makeTestSpec(maxRestartAttempts = 3, runtimeDir = "/tmp/test-runtime"))
        supervisor.start()

        val spawnedSpec = spawner.spawnedSpecs.single()
        val parsed = DaemonLaunchContract.parse(spawnedSpec.args, spawnedSpec.env)
        expect(parsed.endpointName).toBe("test-daemon-ipc")
        expect(parsed.runtimeDir).toBe("/tmp/test-runtime")
        expect(parsed.supervised).toBe(true)
        if (KNodeProcess.pid > 0) {
            expect(parsed.parentPid).toEqual(KNodeProcess.pid.toLong())
        }
        expect(spawnedSpec.env[DaemonLaunchContract.ENV_SUPERVISED]).toBe("1")

        // Non-retryable DaemonExitCodes.CONFIG_ERROR transitions to CRASHED without scheduling restart
        spawner.spawnedHandles.single().simulateExit(code = DaemonExitCodes.CONFIG_ERROR)
        expect(supervisor.state).toEqual(DaemonLifecycleState.CRASHED)
        expect(reasons.any { it?.contains(DaemonExitCodes.describe(DaemonExitCodes.CONFIG_ERROR)) == true }).toBe(true)

        supervisor.dispose()
    }

    it("transitions directly to STOPPED when child exits cleanly with code 0 outside STOPPING") {
        val spawner = FakeDaemonProcessSpawner()
        val supervisor = DaemonSupervisor(processSpawner = spawner)
        supervisor.configure(makeTestSpec())
        supervisor.start()
        expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

        spawner.spawnedHandles[0].simulateExit(code = 0)
        expect(supervisor.state).toEqual(DaemonLifecycleState.STOPPED)
        supervisor.dispose()
    }

    it("handles spawner failure cleanly without leaving stray active process") {
        val failingSpawner = object : DaemonProcessSpawner {
            override val isSupported: Boolean = false
            override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
                throw DaemonExecutableNotFoundException("Missing binary")
            }
        }
        val supervisor = DaemonSupervisor(processSpawner = failingSpawner)
        supervisor.configure(makeTestSpec(maxRestartAttempts = 0))
        supervisor.start()
        expect(supervisor.state).toEqual(DaemonLifecycleState.CRASHED)
        supervisor.dispose()
    }
}
