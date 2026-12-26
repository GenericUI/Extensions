package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.daemon.DaemonExitCodes
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonIpcOp
import com.nexustools.knode.daemon.DaemonLaunchContract
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.daemon.DaemonMetricsSnapshot
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.knode.runtime.KNodeProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Supervises a local daemon process across all 11 [DaemonLifecycleState] transitions,
 * exponential-backoff crash recovery, ring-buffered stdout/stderr logs, health probing,
 * [DaemonLaunchContract] propagation, [DaemonExitCodes] mapping, and observer notifications.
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
    private val logger = NullLogger("DaemonSupervisor")
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val listeners = mutableListOf<DaemonSupervisorListener>()

    private var spec: DaemonSpec? = initialSpec
    private var attachedIpcBridge: DaemonIpcBridge? = ipcBridge
    private var logBuffer: DaemonLogBuffer = DaemonLogBuffer(initialSpec?.logBufferCapacity ?: 2_000)
    private var activeProcess: DaemonProcessHandle? = null
    private var unbindStdout: (() -> Unit)? = null
    private var unbindStderr: (() -> Unit)? = null
    private var unbindExit: (() -> Unit)? = null
    private var unbindIpcEvents: (() -> Unit)? = null

    private var healthJob: Job? = null
    private var restartJob: Job? = null
    private var ipcConnectJob: Job? = null
    private var stopJob: Job? = null
    private var ipcLogSyncJob: Job? = null
    private var stoppingRequested: Boolean = false
    private var ipcConnectedForCurrentRun: Boolean = false
    private var lastRemoteLogSequence: Long = 0L
    private var hasReceivedIpcLogs: Boolean = false
    private var isBackfillingIpcLogs: Boolean = false
    private val pendingBackfillLogEvents = mutableListOf<DaemonLogEntry>()
    private var _lastStartupFailure: DaemonStartupFailure? = null
    internal var skipSelfIpcLogSync: Boolean = false

    private val activeIpcBridge: DaemonIpcBridge?
        get() = lock.withLock { attachedIpcBridge }

    var lastStartupFailure: DaemonStartupFailure?
        get() = lock.withLock { _lastStartupFailure }
        private set(value) {
            lock.withLock {
                _lastStartupFailure = value
            }
        }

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
            resetRemoteLogStateLocked()
            old
        }
        transitionTo(DaemonLifecycleState.INITIALIZING, "Configured daemon '${newSpec.daemonId}'")
        if (prevState == DaemonLifecycleState.UNCONFIGURED || prevState == DaemonLifecycleState.STOPPED) {
            transitionTo(DaemonLifecycleState.STOPPED, "Ready to start '${newSpec.daemonId}'")
        }
    }

    fun reportStartupFailure(failure: DaemonStartupFailure) {
        lock.withLock {
            _lastStartupFailure = failure
        }
        notifyStartupError(failure)
    }

    fun start(waitForWorkload: Boolean = false): DaemonLifecycleState {
        val activeSpec = lock.withLock { spec }
        if (activeSpec == null) {
            transitionTo(DaemonLifecycleState.UNCONFIGURED, "Cannot start without DaemonSpec")
            reportStartupFailure(
                DaemonStartupFailure(
                    daemonId = "daemon",
                    displayName = "Daemon",
                    stage = "configure",
                    summary = "Cannot start without DaemonSpec",
                    recentLogs = recentFailureLogs()
                )
            )
            return DaemonLifecycleState.UNCONFIGURED
        }
        restartJob?.cancel()
        restartJob = null
        ipcConnectJob?.cancel()
        ipcConnectJob = null
        ipcLogSyncJob?.cancel()
        ipcLogSyncJob = null
        lock.withLock {
            stoppingRequested = false
            consecutiveHealthFailures = 0
            ipcConnectedForCurrentRun = false
            _lastStartupFailure = null
            resetRemoteLogStateLocked()
        }
        transitionTo(DaemonLifecycleState.INITIALIZING, "Initializing '${activeSpec.daemonId}'")
        transitionTo(DaemonLifecycleState.STARTING, "Spawning '${activeSpec.displayName}'")

        val bridge = activeIpcBridge
        val endpoint = activeSpec.ipcEndpoint?.trim()?.takeIf { it.isNotEmpty() }
        if (activeSpec.executablePath.isBlank() && activeSpec.launchTarget == null) {
            if (endpoint != null && bridge != null && bridge.isSupported && bridge.connectClient(endpoint, activeSpec.runtimeDir)) {
                lock.withLock {
                    startedAtMs = nowMsProvider()
                    ipcConnectedForCurrentRun = true
                }
                ensureIpcEventListener()
                transitionTo(DaemonLifecycleState.CONNECTED_IDLE, "Connected to IPC endpoint '$endpoint'")
                if (!waitForWorkload) {
                    transitionTo(DaemonLifecycleState.RUNNING, "IPC session active")
                }
                syncIpcLogs()
                startHealthLoop(activeSpec)
                return state
            }
            val missingSummary = "No executablePath or reachable IPC endpoint configured."
            appendLog(DaemonLogLevel.ERROR, "supervisor", missingSummary)
            transitionTo(DaemonLifecycleState.UNCONFIGURED, "Missing executablePath")
            reportStartupFailure(
                DaemonStartupFailure(
                    daemonId = activeSpec.daemonId,
                    displayName = activeSpec.displayName,
                    stage = "locate",
                    summary = missingSummary,
                    executablePath = activeSpec.executablePath,
                    ipcEndpoint = endpoint.orEmpty(),
                    recentLogs = recentFailureLogs()
                )
            )
            return DaemonLifecycleState.UNCONFIGURED
        }

        val spawnSpec = buildSpawnSpecWithContract(activeSpec)
        return try {
            val handle = processSpawner.spawn(spawnSpec)
            attachProcessHandle(handle, activeSpec, waitForWorkload)
            state
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            val summary = t.message?.takeIf { it.isNotBlank() }
                ?: "Failed to spawn '${activeSpec.executablePath}' (${t::class.simpleName ?: "Throwable"})"
            appendLog(
                DaemonLogLevel.ERROR,
                "supervisor",
                "Failed to spawn '${activeSpec.executablePath}': $summary"
            )
            reportStartupFailure(
                DaemonStartupFailure(
                    daemonId = activeSpec.daemonId,
                    displayName = activeSpec.displayName,
                    stage = "spawn",
                    summary = summary,
                    executablePath = activeSpec.executablePath,
                    ipcEndpoint = activeSpec.ipcEndpoint.orEmpty(),
                    stackTrace = t.stackTraceToString(),
                    recentLogs = recentFailureLogs()
                )
            )
            handleUnexpectedTermination(
                exitCode = -1,
                signal = null,
                reason = t.message ?: "Spawn failure",
                emitStartupExitFailure = false
            )
            state
        }
    }

    private fun buildSpawnSpecWithContract(activeSpec: DaemonSpec): DaemonSpec {
        val contractEndpoint = activeSpec.ipcEndpoint?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeSpec.daemonId.trim().takeIf { it.isNotEmpty() }
            ?: "daemon"
        val currentPid = KNodeProcess.pid.toLong().takeIf { it > 0L }
        val contract = DaemonLaunchContract(
            endpointName = contractEndpoint,
            runtimeDir = activeSpec.runtimeDir,
            supervised = true,
            parentPid = currentPid
        )
        val hasEndpointArg = activeSpec.args.any { arg ->
            arg == DaemonLaunchContract.ARG_ENDPOINT || arg.startsWith("${DaemonLaunchContract.ARG_ENDPOINT}=")
        }
        val mergedArgs = if (hasEndpointArg) {
            activeSpec.args
        } else {
            activeSpec.args + contract.toArgs()
        }
        val mergedEnv = linkedMapOf<String, String>()
        mergedEnv.putAll(KNodeProcess.env)
        mergedEnv.putAll(activeSpec.env)
        mergedEnv.putAll(contract.toEnv())
        return activeSpec.copy(args = mergedArgs, env = mergedEnv)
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
        stopJob?.cancel()
        stopJob = null
        restartJob?.cancel()
        restartJob = null
        ipcConnectJob?.cancel()
        ipcConnectJob = null
        ipcLogSyncJob?.cancel()
        ipcLogSyncJob = null
        healthJob?.cancel()
        healthJob = null

        val current = state
        if (current == DaemonLifecycleState.UNCONFIGURED || current == DaemonLifecycleState.STOPPED) {
            return
        }
        transitionTo(DaemonLifecycleState.STOPPING, reason)

        val bridge = activeIpcBridge
        if (bridge != null && bridge.isClientConnected && !bridge.isServerRunning) {
            stopJob = scope.launch {
                try {
                    bridge.shutdown(activeSpec?.shutdownGraceMs ?: 5_000L)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Error) {
                    throw err
                } catch (ex: Exception) {
                    appendLog(
                        DaemonLogLevel.WARN,
                        "supervisor",
                        "Graceful IPC shutdown failed (${ex.message ?: ex}); falling back to SIGTERM"
                    )
                }
                finalizeProcessStop(handle, reason)
            }
            return
        }
        finalizeProcessStop(handle, reason)
    }

    suspend fun stopAsync(reason: String? = "Stopped by user") {
        val activeSpec = lock.withLock { spec }
        val handle = lock.withLock {
            stoppingRequested = true
            activeProcess
        }
        stopJob?.cancel()
        stopJob = null
        restartJob?.cancel()
        restartJob = null
        ipcConnectJob?.cancel()
        ipcConnectJob = null
        ipcLogSyncJob?.cancel()
        ipcLogSyncJob = null
        healthJob?.cancel()
        healthJob = null

        val current = state
        if (current == DaemonLifecycleState.UNCONFIGURED || current == DaemonLifecycleState.STOPPED) {
            return
        }
        transitionTo(DaemonLifecycleState.STOPPING, reason)

        val bridge = activeIpcBridge
        if (bridge != null && bridge.isClientConnected && !bridge.isServerRunning) {
            try {
                bridge.shutdown(activeSpec?.shutdownGraceMs ?: 5_000L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (ex: Exception) {
                appendLog(
                    DaemonLogLevel.WARN,
                    "supervisor",
                    "Graceful IPC shutdown failed (${ex.message ?: ex}); falling back to SIGTERM"
                )
            }
        }
        finalizeProcessStop(handle, reason)
    }

    private fun finalizeProcessStop(handle: DaemonProcessHandle?, reason: String?) {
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
        stopJob?.cancel()
        stopJob = null
        restartJob?.cancel()
        restartJob = null
        ipcConnectJob?.cancel()
        ipcConnectJob = null
        ipcLogSyncJob?.cancel()
        ipcLogSyncJob = null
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
        val bridge = activeIpcBridge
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

    fun attachToRunningIpc(
        reason: String = "Attached to running daemon",
        bridgeOverride: DaemonIpcBridge? = null
    ) {
        var oldUnbind: (() -> Unit)? = null
        lock.withLock {
            if (bridgeOverride != null && attachedIpcBridge !== bridgeOverride) {
                oldUnbind = unbindIpcEvents
                unbindIpcEvents = null
                attachedIpcBridge = bridgeOverride
                resetRemoteLogStateLocked()
            }
            ipcConnectedForCurrentRun = attachedIpcBridge?.isClientConnected == true
            if (startedAtMs == 0L) {
                startedAtMs = nowMsProvider()
            }
            consecutiveCrashCount = 0
            consecutiveHealthFailures = 0
        }
        oldUnbind?.invoke()
        if (state != DaemonLifecycleState.PAUSED) {
            markRunning(reason)
        }
        ensureIpcEventListener()
        syncIpcLogs()
        notifyMetricsUpdated(metricsSnapshot())
    }

    fun ingestRemoteLog(entry: DaemonLogEntry): Boolean {
        val appended = lock.withLock {
            if (entry.sequence > 0L && entry.sequence <= lastRemoteLogSequence) {
                null
            } else {
                if (entry.sequence > 0L) {
                    lastRemoteLogSequence = entry.sequence
                }
                hasReceivedIpcLogs = true
                logBuffer.appendEntry(entry)
            }
        } ?: return false
        notifyLogAppended(appended)
        return true
    }

    fun syncIpcLogs() {
        if (lock.withLock { skipSelfIpcLogSync && spec?.executablePath.isNullOrBlank() && spec?.launchTarget == null }) {
            return
        }
        val bridge = activeIpcBridge ?: return
        if (!bridge.isClientConnected) return
        ensureIpcEventListener()
        val jobToStart: Job? = lock.withLock {
            if (ipcLogSyncJob?.isActive == true) {
                null
            } else {
                val limit = spec?.logBufferCapacity ?: 2_000
                isBackfillingIpcLogs = true
                pendingBackfillLogEvents.clear()
                scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val afterSeq = lock.withLock { lastRemoteLogSequence }
                        val fetched = bridge.getLogs(
                            minimumLevel = DaemonLogLevel.TRACE,
                            limit = limit,
                            afterSequence = afterSeq
                        )
                        for (entry in fetched.sortedBy { it.sequence }) {
                            ingestRemoteLog(entry)
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        logger.warn("Failed to sync IPC daemon logs: ${t.message ?: t::class.simpleName}")
                    } finally {
                        val buffered = lock.withLock {
                            isBackfillingIpcLogs = false
                            val copy = pendingBackfillLogEvents.sortedBy { it.sequence }
                            pendingBackfillLogEvents.clear()
                            copy
                        }
                        if (isActive) {
                            for (entry in buffered) {
                                ingestRemoteLog(entry)
                            }
                        }
                    }
                }.also { created ->
                    ipcLogSyncJob = created
                }
            }
        }
        jobToStart?.start()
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
            ipcConnected = attachedIpcBridge?.isClientConnected == true,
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
        ipcConnectJob?.cancel()
        ipcConnectJob = null
        ipcLogSyncJob?.cancel()
        ipcLogSyncJob = null
        val ipcUnbind = lock.withLock {
            val unbind = unbindIpcEvents
            unbindIpcEvents = null
            listeners.clear()
            pendingBackfillLogEvents.clear()
            isBackfillingIpcLogs = false
            unbind
        }
        ipcUnbind?.invoke()
        detachProcessHandle()
        scope.cancel()
    }

    private fun attachProcessHandle(
        handle: DaemonProcessHandle,
        activeSpec: DaemonSpec,
        waitForWorkload: Boolean
    ) {
        detachProcessHandle()
        ipcConnectJob?.cancel()
        ipcConnectJob = null
        val outUnsub = handle.onStdoutLine { line ->
            val suppressStdout = lock.withLock {
                hasReceivedIpcLogs && spec?.captureStdoutWhenIpcLogsActive != true
            }
            if (!suppressStdout) {
                appendLog(DaemonLogLevel.INFO, "stdout", line)
            }
        }
        val errUnsub = handle.onStderrLine { line ->
            appendLog(DaemonLogLevel.ERROR, "stderr", line)
        }
        val exitUnsub = handle.onExit { code, signal ->
            onProcessExited(code, signal)
        }
        val bridge = activeIpcBridge
        lock.withLock {
            activeProcess = handle
            unbindStdout = outUnsub
            unbindStderr = errUnsub
            unbindExit = exitUnsub
            startedAtMs = nowMsProvider()
            ipcConnectedForCurrentRun = bridge?.isClientConnected == true
        }
        activeSpec.ipcEndpoint?.trim()?.takeIf { it.isNotEmpty() }?.let { endpoint ->
            if (bridge != null && bridge.isSupported) {
                if (bridge.isClientConnected) {
                    ensureIpcEventListener()
                    syncIpcLogs()
                } else {
                    ipcConnectJob = scope.launch {
                        var attempt = 0
                        while (isActive &&
                            attempt < IPC_CONNECT_MAX_ATTEMPTS &&
                            handle.isAlive &&
                            !bridge.isClientConnected &&
                            lock.withLock { activeProcess === handle && !stoppingRequested }
                        ) {
                            val connected = try {
                                bridge.connectClientAsync(endpoint, activeSpec.runtimeDir, timeoutMs = 500)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (err: Error) {
                                throw err
                            } catch (_: Exception) {
                                false
                            }
                            if (connected || bridge.isClientConnected) {
                                lock.withLock {
                                    ipcConnectedForCurrentRun = true
                                }
                                ensureIpcEventListener()
                                syncIpcLogs()
                                notifyMetricsUpdated(metricsSnapshot())
                                break
                            }
                            attempt++
                            if (attempt < IPC_CONNECT_MAX_ATTEMPTS &&
                                isActive &&
                                handle.isAlive &&
                                !bridge.isClientConnected &&
                                lock.withLock { activeProcess === handle && !stoppingRequested }
                            ) {
                                delayProvider(IPC_CONNECT_RETRY_DELAY_MS)
                            }
                        }
                    }
                }
            }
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
        val prevState = state
        val (wasStopping, hadIpcConnected) = lock.withLock {
            val res = stoppingRequested to ipcConnectedForCurrentRun
            ipcConnectedForCurrentRun = false
            resetRemoteLogStateLocked()
            res
        }
        ipcConnectJob?.cancel()
        ipcConnectJob = null
        ipcLogSyncJob?.cancel()
        ipcLogSyncJob = null
        detachProcessHandle()
        healthJob?.cancel()
        healthJob = null
        if (wasStopping || prevState == DaemonLifecycleState.STOPPING || prevState == DaemonLifecycleState.STOPPED) {
            lock.withLock { startedAtMs = 0L }
            transitionTo(DaemonLifecycleState.STOPPED, "Exited cleanly (code=${exitCode ?: 0})")
            return
        }
        if (exitCode == DaemonExitCodes.OK && signal == null) {
            lock.withLock { startedAtMs = 0L }
            transitionTo(DaemonLifecycleState.STOPPED, DaemonExitCodes.describe(DaemonExitCodes.OK))
            return
        }
        val codeDesc = exitCode?.let { DaemonExitCodes.describe(it) } ?: "signal=$signal"
        val nonRetryable = exitCode == DaemonExitCodes.CONFIG_ERROR ||
            exitCode == DaemonExitCodes.IPC_BIND_FAILED ||
            exitCode == DaemonExitCodes.FATAL ||
            exitCode == DaemonExitCodes.ALREADY_RUNNING
        val exitedBeforeRunning = prevState == DaemonLifecycleState.INITIALIZING ||
            prevState == DaemonLifecycleState.STARTING ||
            prevState == DaemonLifecycleState.CONNECTED_IDLE
        handleUnexpectedTermination(
            exitCode = exitCode,
            signal = signal,
            reason = "Process terminated unexpectedly ($codeDesc, code=$exitCode, signal=$signal)",
            forceNoRestart = nonRetryable,
            exitedBeforeRunning = exitedBeforeRunning,
            hadIpcConnected = hadIpcConnected,
            emitStartupExitFailure = true
        )
    }

    private fun handleUnexpectedTermination(
        exitCode: Int?,
        signal: String?,
        reason: String,
        forceNoRestart: Boolean = false,
        exitedBeforeRunning: Boolean = false,
        hadIpcConnected: Boolean = true,
        emitStartupExitFailure: Boolean = false
    ) {
        healthJob?.cancel()
        healthJob = null
        val activeSpec = lock.withLock { spec } ?: return
        val attempt = lock.withLock {
            startedAtMs = 0L
            consecutiveCrashCount++
            consecutiveCrashCount
        }
        val willRestart = !forceNoRestart && activeSpec.restartOnCrash && attempt <= activeSpec.maxRestartAttempts
        transitionTo(DaemonLifecycleState.CRASHED, reason)
        notifyCrashDetected(exitCode, signal, attempt, willRestart)

        if (!willRestart) {
            val detail = if (forceNoRestart) {
                "Non-retryable daemon exit ($reason); automatic restart disabled."
            } else {
                "Crash recovery exhausted after $attempt attempt(s) (max=${activeSpec.maxRestartAttempts})."
            }
            appendLog(DaemonLogLevel.ERROR, "supervisor", detail)
        }

        val bridge = activeIpcBridge
        val ipcNeverConnected = activeSpec.ipcEndpoint?.isNotBlank() == true &&
            bridge != null &&
            bridge.isSupported &&
            !hadIpcConnected
        if (emitStartupExitFailure && (exitedBeforeRunning || forceNoRestart || ipcNeverConnected || !willRestart)) {
            reportStartupFailure(
                DaemonStartupFailure(
                    daemonId = activeSpec.daemonId,
                    displayName = activeSpec.displayName,
                    stage = "startup-exit",
                    summary = reason,
                    executablePath = activeSpec.executablePath,
                    ipcEndpoint = activeSpec.ipcEndpoint.orEmpty(),
                    exitCode = exitCode,
                    signal = signal,
                    recentLogs = recentFailureLogs()
                )
            )
        }

        if (!willRestart) {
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
        publishSupervisorEvent(
            "state.changed",
            BinaryValue.ofObject(
                linkedMapOf(
                    "previous" to BinaryValue.ofString(prev.name),
                    "current" to BinaryValue.ofString(next.name),
                    "reason" to BinaryValue.ofString(reason.orEmpty())
                )
            )
        )
        notifyMetricsUpdated(metricsSnapshot())
    }

    private fun notifyLogAppended(entry: DaemonLogEntry) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onLogAppended(entry)
        }
        publishSupervisorEvent(
            "log.appended",
            BinaryValue.ofObject(
                linkedMapOf(
                    "level" to BinaryValue.ofString(entry.level.name),
                    "source" to BinaryValue.ofString(entry.source),
                    "message" to BinaryValue.ofString(entry.message),
                    "timestampMs" to BinaryValue.ofLong(entry.timestampMs)
                )
            )
        )
    }

    private fun notifyHealthUpdated(health: DaemonHealthSnapshot) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onHealthUpdated(health)
        }
        publishSupervisorEvent(
            "health.updated",
            BinaryValue.ofObject(
                linkedMapOf(
                    "state" to BinaryValue.ofString(health.state.name),
                    "healthy" to BinaryValue.ofBoolean(health.healthy),
                    "message" to BinaryValue.ofString(health.message.orEmpty())
                )
            )
        )
    }

    private fun publishSupervisorEvent(eventName: String, payload: BinaryValue) {
        val bridge = activeIpcBridge ?: return
        if (bridge.isSupported && bridge.isServerRunning) {
            bridge.publishEvent(eventName, payload)
        }
    }

    private fun ensureIpcEventListener() {
        val bridge = activeIpcBridge ?: return
        val shouldAttach = lock.withLock { unbindIpcEvents == null }
        if (!shouldAttach) return
        val unbind = bridge.onEvent { ev ->
            if (ev.eventName == DaemonIpcOp.EVENT_LOG) {
                val entry = DaemonIpcBridge.decodeLogEntry(ev.payload) ?: return@onEvent
                handleIpcLogEvent(entry)
            }
        }
        val needsCleanup = lock.withLock {
            if (unbindIpcEvents == null) {
                unbindIpcEvents = unbind
                false
            } else {
                true
            }
        }
        if (needsCleanup) {
            unbind()
        }
    }

    private fun handleIpcLogEvent(entry: DaemonLogEntry) {
        val queued = lock.withLock {
            if (isBackfillingIpcLogs) {
                pendingBackfillLogEvents.add(entry)
                true
            } else {
                false
            }
        }
        if (!queued) {
            ingestRemoteLog(entry)
        }
    }

    private fun resetRemoteLogStateLocked() {
        hasReceivedIpcLogs = false
        lastRemoteLogSequence = 0L
        isBackfillingIpcLogs = false
        pendingBackfillLogEvents.clear()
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

    private fun notifyStartupError(failure: DaemonStartupFailure) {
        val snapshot = lock.withLock { listeners.toList() }
        for (listener in snapshot) {
            listener.onStartupError(failure)
        }
    }

    private fun recentFailureLogs(): List<String> = lock.withLock {
        logBuffer.tail(RECENT_FAILURE_LOG_LIMIT).map { it.formatLine() }
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private companion object {
        const val IPC_CONNECT_RETRY_DELAY_MS: Long = 200L
        const val IPC_CONNECT_MAX_ATTEMPTS: Int = 50
        const val RECENT_FAILURE_LOG_LIMIT: Int = 25
    }
}
