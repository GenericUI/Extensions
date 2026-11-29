package com.nexustools.genericui.ext.daemongui

import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Supervises a local daemon process across all 11 [DaemonLifecycleState] transitions,
 * exponential-backoff crash recovery, ring-buffered stdout/stderr logs, health probing,
 * and observer notifications.
 */
class DaemonSupervisor(
    initialSpec: DaemonSpec? = null,
    private val processSpawner: DaemonProcessSpawner = PlatformDaemonProcessSpawner,
    private val ipcBridge: DaemonIpcBridge? = null,
    private val dispatcher: CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
    private val nowMsProvider: () -> Long = { KNodeEventLoop.default.hook.currentTimeMillis() },
    private val delayProvider: suspend (Long) -> Unit = { ms -> delay(ms) }
) {
    private val lock = KNodePlatformLock()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val listeners = mutableListOf<DaemonSupervisorListener>()

    private var spec: DaemonSpec? = initialSpec
    private var logBuffer: DaemonLogBuffer = DaemonLogBuffer(initialSpec?.logBufferCapacity ?: 2_000)
    private var activeProcess: DaemonProcessHandle? = null
    private var unbindStdout: (() -> Unit)? = null
    private var unbindStderr: (() -> Unit)? = null
    private var unbindExit: (() -> Unit)? = null

    private var healthJob: Job? = null
    private var restartJob: Job? = null
    private var stoppingRequested: Boolean = false

    private var currentState: DaemonLifecycleState = if (initialSpec == null) {
        DaemonLifecycleState.UNCONFIGURED
    } else {
        DaemonLifecycleState.STOPPED
    }
    private var startedAtMs: Long = 0L
    private var restartCount: Int = 0
    private var consecutiveCrashCount: Int = 0
    private var consecutiveHealthFailures: Int = 0
    private var lastHealthSnapshot: DaemonHealthSnapshot = DaemonHealthSnapshot(state = currentState)
    private var settingsMap: LinkedHashMap<String, Any?> = LinkedHashMap(initialSpec?.initialSettings ?: emptyMap())
    private var customMetrics: LinkedHashMap<String, String> = LinkedHashMap()

    val state: DaemonLifecycleState
        get() = lock.withLock { currentState }

    val currentSpec: DaemonSpec?
        get() = lock.withLock { spec }

    val logs: DaemonLogBuffer
        get() = lock.withLock { logBuffer }

    fun addListener(listener: DaemonSupervisorListener): () -> Unit {
        lock.withLock {
            if (listener !in listeners) {
                listeners.add(listener)
            }
        }
        return { removeListener(listener) }
    }

    fun removeListener(listener: DaemonSupervisorListener) {
        lock.withLock {
            listeners.remove(listener)
        }
    }

    fun configure(newSpec: DaemonSpec) {
        val prevState = lock.withLock {
            val old = currentState
            spec = newSpec
            logBuffer = DaemonLogBuffer(newSpec.logBufferCapacity)
            settingsMap = LinkedHashMap(newSpec.initialSettings)
            consecutiveCrashCount = 0
            consecutiveHealthFailures = 0
            old
        }
        transitionTo(DaemonLifecycleState.INITIALIZING, "Configured daemon '${newSpec.daemonId}'")
        if (prevState == DaemonLifecycleState.UNCONFIGURED || prevState == DaemonLifecycleState.STOPPED) {
            transitionTo(DaemonLifecycleState.STOPPED, "Ready to start '${newSpec.daemonId}'")
        }
    }

    fun start(waitForWorkload: Boolean = false): DaemonLifecycleState {
        val activeSpec = lock.withLock { spec }
        if (activeSpec == null) {
            transitionTo(DaemonLifecycleState.UNCONFIGURED, "Cannot start without DaemonSpec")
            return DaemonLifecycleState.UNCONFIGURED
        }
        restartJob?.cancel()
        restartJob = null
        lock.withLock {
            stoppingRequested = false
            consecutiveHealthFailures = 0
        }
        transitionTo(DaemonLifecycleState.INITIALIZING, "Initializing '${activeSpec.daemonId}'")
        transitionTo(DaemonLifecycleState.STARTING, "Spawning '${activeSpec.displayName}'")

        val endpoint = activeSpec.ipcEndpoint?.trim()?.takeIf { it.isNotEmpty() }
        if (activeSpec.executablePath.isBlank()) {
            if (endpoint != null && ipcBridge != null && ipcBridge.connectClient(endpoint)) {
                lock.withLock {
                    startedAtMs = nowMsProvider()
                }
                transitionTo(DaemonLifecycleState.CONNECTED_IDLE, "Connected to IPC endpoint '$endpoint'")
                if (!waitForWorkload) {
                    transitionTo(DaemonLifecycleState.RUNNING, "IPC session active")
                }
                startHealthLoop(activeSpec)
                return state
            }
            appendLog(DaemonLogLevel.ERROR, "supervisor", "No executablePath or reachable IPC endpoint configured.")
            transitionTo(DaemonLifecycleState.UNCONFIGURED, "Missing executablePath")
            return DaemonLifecycleState.UNCONFIGURED
        }

        return try {
            val handle = processSpawner.spawn(activeSpec)
            attachProcessHandle(handle, activeSpec, waitForWorkload)
            state
        } catch (t: Throwable) {
            appendLog(
                DaemonLogLevel.ERROR,
                "supervisor",
                "Failed to spawn '${activeSpec.executablePath}': ${t.message ?: t::class.simpleName}"
            )
            handleUnexpectedTermination(exitCode = -1, signal = null, reason = t.message ?: "Spawn failure")
            state
        }
    }

    fun markConnectedIdle(reason: String? = "Connected and awaiting work") {
        transitionTo(DaemonLifecycleState.CONNECTED_IDLE, reason)
    }

    fun markRunning(reason: String? = "Daemon active") {
        lock.withLock {
            if (startedAtMs == 0L) {
                startedAtMs = nowMsProvider()
            }
            consecutiveCrashCount = 0
            consecutiveHealthFailures = 0
        }
        transitionTo(DaemonLifecycleState.RUNNING, reason)
    }

    fun pause(reason: String? = "Paused by user") {
        val current = state
        if (current == DaemonLifecycleState.RUNNING ||
            current == DaemonLifecycleState.CONNECTED_IDLE ||
            current == DaemonLifecycleState.DEGRADED
        ) {
            transitionTo(DaemonLifecycleState.PAUSED, reason)
        }
    }

    fun resume(reason: String? = "Resumed by user") {
        if (state == DaemonLifecycleState.PAUSED) {
            transitionTo(DaemonLifecycleState.RUNNING, reason)
        }
    }

    fun stop(reason: String? = "Stopped by user") {
        val activeSpec = lock.withLock { spec }
        val handle = lock.withLock {
            stoppingRequested = true
            activeProcess
        }
        restartJob?.cancel()
        restartJob = null
        healthJob?.cancel()
        healthJob = null

        val current = state
        if (current == DaemonLifecycleState.UNCONFIGURED || current == DaemonLifecycleState.STOPPED) {
            return
        }
        transitionTo(DaemonLifecycleState.STOPPING, reason)

        if (ipcBridge != null && ipcBridge.isClientConnected) {
            scope.launch {
                try {
                    ipcBridge.shutdown(activeSpec?.shutdownGraceMs ?: 5_000L)
                } catch (_: Throwable) {
                    // Fall back to OS process signal below.
                }
            }
        }
        if (handle != null) {
            if (handle.isAlive) {
                handle.kill("SIGTERM")
            }
            detachProcessHandle()
        }
        lock.withLock {
            startedAtMs = 0L
            consecutiveCrashCount = 0
            consecutiveHealthFailures = 0
        }
        transitionTo(DaemonLifecycleState.STOPPED, reason)
    }

    fun restart(reason: String? = "Manual restart requested") {
        val activeSpec = lock.withLock { spec }
        if (activeSpec == null) {
            transitionTo(DaemonLifecycleState.UNCONFIGURED, "Cannot restart without DaemonSpec")
            return
        }
        restartJob?.cancel()
        restartJob = null
        healthJob?.cancel()
        healthJob = null
        transitionTo(DaemonLifecycleState.RESTARTING, reason)
        val handle = lock.withLock {
            stoppingRequested = true
            activeProcess
        }
        if (handle != null) {
            if (handle.isAlive) {
                handle.kill("SIGTERM")
            }
            detachProcessHandle()
        }
        lock.withLock {
            restartCount++
            stoppingRequested = false
            consecutiveCrashCount = 0
            consecutiveHealthFailures = 0
        }
        start()
    }

    fun reportHealth(snapshot: DaemonHealthSnapshot) {
        val activeSpec = lock.withLock { spec } ?: return
        val updated = lock.withLock {
            if (snapshot.healthy) {
                consecutiveHealthFailures = 0
                consecutiveCrashCount = 0
                snapshot.copy(
                    state = if (currentState == DaemonLifecycleState.PAUSED) DaemonLifecycleState.PAUSED else DaemonLifecycleState.RUNNING,
                    consecutiveFailures = 0,
                    pid = snapshot.pid ?: activeProcess?.pid
                )
            } else {
                consecutiveHealthFailures++
                snapshot.copy(
                    consecutiveFailures = consecutiveHealthFailures,
                    pid = snapshot.pid ?: activeProcess?.pid
                )
            }
        }
        lock.withLock {
            lastHealthSnapshot = updated
        }
        notifyHealthUpdated(updated)
        notifyMetricsUpdated(metricsSnapshot())

        if (updated.healthy) {
            val cur = state
            if (cur == DaemonLifecycleState.STARTING ||
                cur == DaemonLifecycleState.CONNECTED_IDLE ||
                cur == DaemonLifecycleState.DEGRADED
            ) {
                transitionTo(DaemonLifecycleState.RUNNING, updated.message ?: "Health check OK")
            }
        } else {
            val fails = updated.consecutiveFailures
            if (fails >= activeSpec.healthMissThreshold) {
                appendLog(
                    DaemonLogLevel.ERROR,
                    "supervisor",
                    "Health check failed $fails consecutive times (threshold=${activeSpec.healthMissThreshold}); triggering crash recovery."
                )
                handleUnexpectedTermination(exitCode = -1, signal = "HEALTH_TIMEOUT", reason = updated.message ?: "Health probe miss threshold reached")
            } else if (fails >= activeSpec.healthDegradedThreshold && state == DaemonLifecycleState.RUNNING) {
                transitionTo(DaemonLifecycleState.DEGRADED, updated.message ?: "Health probe degraded ($fails misses)")
            }
        }
    }

    suspend fun runSingleHealthProbe(): DaemonHealthSnapshot {
        val bridge = ipcBridge
        val ts = nowMsProvider()
        val snap = if (bridge != null && bridge.isClientConnected) {
            val start = ts
            val probed = bridge.ping()
            val end = nowMsProvider()
            probed.copy(
                latencyMs = (end - start).coerceAtLeast(0L),
                timestampMs = end
            )
        } else {
            val alive = lock.withLock { activeProcess?.isAlive == true }
            DaemonHealthSnapshot(
                state = state,
                healthy = alive,
                latencyMs = 0L,
                timestampMs = ts,
                pid = lock.withLock { activeProcess?.pid },
                message = if (alive) "Process alive" else "Process not alive"
            )
        }
        reportHealth(snap)
        return snap
    }

    fun appendLog(
        level: DaemonLogLevel = DaemonLogLevel.INFO,
        source: String = "stdout",
        message: String
    ): DaemonLogEntry {
        val entry = lock.withLock {
            logBuffer.append(
                level = level,
                source = source,
                message = message,
                timestampMs = nowMsProvider()
            )
        }
        notifyLogAppended(entry)
        return entry
    }

    fun logs(
        minimumLevel: DaemonLogLevel = DaemonLogLevel.TRACE,
        searchQuery: String = ""
    ): List<DaemonLogEntry> = lock.withLock {
        logBuffer.filter(minimumLevel, searchQuery)
    }

    fun clearLogs() {
        lock.withLock {
            logBuffer.clear()
        }
    }

    fun currentSettingsSnapshot(): Map<String, Any?> = lock.withLock {
        LinkedHashMap(settingsMap)
    }

    fun applySettingsUpdate(values: Map<String, Any?>): Boolean {
        lock.withLock {
            settingsMap.putAll(values)
        }
        appendLog(DaemonLogLevel.INFO, "config", "Updated ${values.size} daemon configuration key(s).")
        return true
    }

    fun updateCustomMetric(key: String, value: String) {
        lock.withLock {
            customMetrics[key] = value
        }
        notifyMetricsUpdated(metricsSnapshot())
    }

    fun healthSnapshot(): DaemonHealthSnapshot = lock.withLock {
        lastHealthSnapshot.copy(
            state = currentState,
            pid = activeProcess?.pid ?: lastHealthSnapshot.pid
        )
    }

    fun metricsSnapshot(): DaemonMetricsSnapshot = lock.withLock {
        val now = nowMsProvider()
        val uptime = if (startedAtMs > 0L && currentState.isActive) (now - startedAtMs).coerceAtLeast(0L) else 0L
        DaemonMetricsSnapshot(
            daemonId = spec?.daemonId.orEmpty(),
            state = currentState,
            pid = activeProcess?.pid,
            uptimeMs = uptime,
            restartCount = restartCount,
            consecutiveCrashCount = consecutiveCrashCount,
            lastHealthLatencyMs = lastHealthSnapshot.latencyMs,
            ipcConnected = ipcBridge?.isClientConnected == true,
            customMetrics = LinkedHashMap(customMetrics)
        )
    }

    fun computeRestartDelayMs(attempt: Int): Long {
        val activeSpec = lock.withLock { spec } ?: return 1_000L
        val base = activeSpec.restartBackoffMs.coerceAtLeast(1L)
        val cap = activeSpec.maxRestartBackoffMs.coerceAtLeast(base)
        val shift = (attempt - 1).coerceIn(0, 20)
        val factor = 1L shl shift
        val raw = if (base > Long.MAX_VALUE / factor) cap else base * factor
        return minOf(raw, cap)
    }

    fun dispose() {
        healthJob?.cancel()
        healthJob = null
        restartJob?.cancel()
        restartJob = null
        detachProcessHandle()
        lock.withLock {
            listeners.clear()
        }
        scope.cancel()
    }

    private fun attachProcessHandle(
        handle: DaemonProcessHandle,
        activeSpec: DaemonSpec,
        waitForWorkload: Boolean
    ) {
        detachProcessHandle()
        val outUnsub = handle.onStdoutLine { line ->
            appendLog(DaemonLogLevel.INFO, "stdout", line)
        }
        val errUnsub = handle.onStderrLine { line ->
            appendLog(DaemonLogLevel.ERROR, "stderr", line)
        }
        val exitUnsub = handle.onExit { code, signal ->
            onProcessExited(code, signal)
        }
        lock.withLock {
            activeProcess = handle
            unbindStdout = outUnsub
            unbindStderr = errUnsub
            unbindExit = exitUnsub
            startedAtMs = nowMsProvider()
        }
        activeSpec.ipcEndpoint?.trim()?.takeIf { it.isNotEmpty() }?.let { endpoint ->
            ipcBridge?.connectClient(endpoint)
        }
        transitionTo(DaemonLifecycleState.CONNECTED_IDLE, "Process started (pid=${handle.pid ?: "unknown"})")
        if (!waitForWorkload) {
            transitionTo(DaemonLifecycleState.RUNNING, "Process running (pid=${handle.pid ?: "unknown"})")
        }
        startHealthLoop(activeSpec)
        notifyMetricsUpdated(metricsSnapshot())
    }

    private fun detachProcessHandle() {
        val (outU, errU, exU, proc) = lock.withLock {
            val res = Quad(unbindStdout, unbindStderr, unbindExit, activeProcess)
            unbindStdout = null
            unbindStderr = null
            unbindExit = null
            activeProcess = null
            res
        }
        outU?.invoke()
        errU?.invoke()
        exU?.invoke()
        proc?.close()
    }

    private fun onProcessExited(exitCode: Int?, signal: String?) {
        val wasStopping = lock.withLock { stoppingRequested }
        detachProcessHandle()
        healthJob?.cancel()
        healthJob = null
        if (wasStopping || state == DaemonLifecycleState.STOPPING || state == DaemonLifecycleState.STOPPED) {
            lock.withLock { startedAtMs = 0L }
            transitionTo(DaemonLifecycleState.STOPPED, "Exited cleanly (code=${exitCode ?: 0})")
            return
        }
        if (exitCode == 0 && signal == null) {
            lock.withLock { startedAtMs = 0L }
            transitionTo(DaemonLifecycleState.STOPPED, "Process exited with code 0")
            return
        }
        handleUnexpectedTermination(
            exitCode = exitCode,
            signal = signal,
            reason = "Process terminated unexpectedly (code=$exitCode, signal=$signal)"
        )
    }

    private fun handleUnexpectedTermination(
        exitCode: Int?,
        signal: String?,
        reason: String
    ) {
        healthJob?.cancel()
        healthJob = null
        val activeSpec = lock.withLock { spec } ?: return
        val attempt = lock.withLock {
            startedAtMs = 0L
            consecutiveCrashCount++
            consecutiveCrashCount
        }
        val willRestart = activeSpec.restartOnCrash && attempt <= activeSpec.maxRestartAttempts
        transitionTo(DaemonLifecycleState.CRASHED, reason)
        notifyCrashDetected(exitCode, signal, attempt, willRestart)

        if (!willRestart) {
            appendLog(
                DaemonLogLevel.ERROR,
                "supervisor",
                "Crash recovery exhausted after $attempt attempt(s) (max=${activeSpec.maxRestartAttempts})."
            )
            return
        }

        val delayMs = computeRestartDelayMs(attempt)
        appendLog(
            DaemonLogLevel.WARN,
            "supervisor",
            "Scheduling restart attempt $attempt/${activeSpec.maxRestartAttempts} in ${delayMs}ms."
        )
        transitionTo(DaemonLifecycleState.RESTARTING, "Waiting ${delayMs}ms before restart attempt $attempt")
        restartJob?.cancel()
        restartJob = scope.launch {
            delayProvider(delayMs)
            val shouldContinue = lock.withLock { !stoppingRequested && currentState == DaemonLifecycleState.RESTARTING }
            if (shouldContinue) {
                lock.withLock {
                    restartCount++
                }
                start()
            }
        }
    }

    private fun startHealthLoop(activeSpec: DaemonSpec) {
        healthJob?.cancel()
        val intervalMs = activeSpec.healthCheckIntervalMs
        if (intervalMs <= 0L) return
        healthJob = scope.launch {
            while (isActive) {
                delayProvider(intervalMs)
                val active = lock.withLock {
                    !stoppingRequested &&
                        (currentState == DaemonLifecycleState.RUNNING ||
                            currentState == DaemonLifecycleState.CONNECTED_IDLE ||
                            currentState == DaemonLifecycleState.DEGRADED)
                }
                if (!active) break
                runSingleHealthProbe()
            }
        }
    }

    private fun transitionTo(next: DaemonLifecycleState, reason: String?) {
        val prev = lock.withLock {
            if (currentState == next) {
                null
            } else {
                val old = currentState
                currentState = next
                lastHealthSnapshot = lastHealthSnapshot.copy(
                    state = next,
                    healthy = next == DaemonLifecycleState.RUNNING || next == DaemonLifecycleState.CONNECTED_IDLE,
                    timestampMs = nowMsProvider(),
                    pid = activeProcess?.pid
                )
                old
            }
        } ?: return
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onStateChanged(prev, next, reason)
        }
        notifyMetricsUpdated(metricsSnapshot())
    }

    private fun notifyLogAppended(entry: DaemonLogEntry) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onLogAppended(entry)
        }
    }

    private fun notifyHealthUpdated(health: DaemonHealthSnapshot) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onHealthUpdated(health)
        }
    }

    private fun notifyMetricsUpdated(metrics: DaemonMetricsSnapshot) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onMetricsUpdated(metrics)
        }
    }

    private fun notifyCrashDetected(
        exitCode: Int?,
        signal: String?,
        attempt: Int,
        willRestart: Boolean
    ) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onCrashDetected(exitCode, signal, attempt, willRestart)
        }
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )
}
