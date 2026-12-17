package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Singleton-capable GPU process supervisor managing startup, 256-bit OS CSPRNG auth token
 * provisioning, real desktop `-gpu` subprocess spawning, watchdog ping monitoring, crash/TDR
 * recovery with backend escalation (`VULKAN` -> `ANGLE_GLES` -> `SWIFTSHADER` -> `CPU_FALLBACK`),
 * and epoch notifications to attached clients.
 */
@OptIn(ExperimentalAtomicApi::class)
class GpuProcessManager(
    initialConfig: GpuProcessConfig = GpuProcessConfig(),
    private val transportFactory: () -> GpuProcessTransport = { InMemoryGpuProcessTransport() },
    private val forceSoftwareForEngine: Boolean = false,
    private val useInMemorySurfaces: Boolean = false,
    private val nowMsProvider: () -> Long = { KNodeEventLoop.default.hook.currentTimeMillis() }
) {
    private val lock = KNodePlatformLock()
    private val runningFlag = AtomicBoolean(false)
    private val epochCounter = AtomicLong(1L)
    private val attachedClients = LinkedHashMap<String, GpuProcessClient>()
    private val recentCrashTimestamps = ArrayDeque<Long>()

    var config: GpuProcessConfig = initialConfig
        private set

    var authToken: String = generateAuthToken256Bit()
        private set

    var activeBackendKind: GpuProcessBackendKind = initialBackendFor(initialConfig)
        private set

    var crashCount: Int = 0
        private set

    var restartCount: Int = 0
        private set

    var degradedToCpuFallback: Boolean = false
        private set

    var lastCrashReason: String? = null
        private set

    private var transport: GpuProcessTransport? = null
    private var serviceEngine: GpuServiceEngine? = null
    private var subprocessHandle: GpuSubprocessHandle? = null
    private var watchdogClient: GpuProcessClient? = null
    private var launchedCapabilities: GpuProcessCapabilities? = null
    private var latestTelemetry: GpuProcessTelemetrySnapshot? = null
    private var endpointName: String = "genericui-gpu"
    private var activeRuntimeDir: String = ""
    private var launchSequence: Long = 0L

    val isRunning: Boolean
        get() = lock.withLock {
            runningFlag.load() && (subprocessHandle?.isAlive() ?: (transport?.isServerRunning == true))
        }

    val epochId: Long
        get() = epochCounter.load()

    val activeTransport: GpuProcessTransport?
        get() = lock.withLock { transport }

    val resolvedEndpoint: String?
        get() = lock.withLock { transport?.resolvedEndpoint ?: endpointName }

    val activeExecutionMode: GpuExecutionMode
        get() = lock.withLock {
            serviceEngine?.capabilities?.executionMode
                ?: launchedCapabilities?.executionMode
                ?: GpuExecutionMode.UNAVAILABLE
        }

    val activeAdapterName: String
        get() = lock.withLock {
            serviceEngine?.capabilities?.adapterName
                ?: launchedCapabilities?.adapterName
                ?: "Unavailable"
        }

    fun configure(newConfig: GpuProcessConfig) {
        lock.withLock {
            config = newConfig
            if (!runningFlag.load()) {
                activeBackendKind = initialBackendFor(newConfig)
                degradedToCpuFallback = false
                recentCrashTimestamps.clear()
            }
        }
    }

    fun ensureStarted(): GpuProcessCapabilities {
        return lock.withLock {
            if (runningFlag.load()) {
                val handle = subprocessHandle
                if (handle != null && handle.isAlive()) {
                    return@withLock launchedCapabilities ?: GpuProcessCapabilities()
                }
                if (serviceEngine != null && transport?.isServerRunning == true) {
                    return@withLock serviceEngine!!.capabilities
                }
            }
            startLocked(epochCounter.load())
        }
    }

    suspend fun attachClient(clientId: String): GpuProcessClient {
        ensureStarted()
        val client = lock.withLock {
            attachedClients.getOrPut(clientId) { GpuProcessClient(clientId) }
        }
        val (currentTransport, endpoint, runtimeDirSnapshot, token) = lock.withLock {
            AttachSnapshot(
                transport = transport,
                endpoint = transport?.resolvedEndpoint ?: endpointName,
                runtimeDir = activeRuntimeDir,
                authToken = authToken
            )
        }
        if (currentTransport == null) {
            throw IllegalStateException("GPU process transport unavailable")
        }
        if (!client.isAuthenticated) {
            val ok = client.connect(
                transport = currentTransport,
                endpointName = endpoint,
                authToken = token,
                runtimeDir = runtimeDirSnapshot
            )
            if (!ok) {
                throw IllegalStateException("Failed to authenticate GPU client '$clientId': ${client.lastError}")
            }
            client.createContext()
        }
        return client
    }

    fun registerExternalClient(client: GpuProcessClient) {
        lock.withLock {
            attachedClients[client.clientId] = client
        }
    }

    fun detachClient(clientId: String) {
        val removed = lock.withLock { attachedClients.remove(clientId) }
        removed?.close()
    }

    fun telemetrySnapshot(): GpuProcessTelemetrySnapshot = lock.withLock {
        serviceEngine?.telemetrySnapshot()?.let { return@withLock it }
        val pid = subprocessHandle?.pid
        val cached = latestTelemetry
        if (cached != null) {
            return@withLock cached.copy(
                epochId = epochCounter.load(),
                crashCount = crashCount,
                restartCount = restartCount,
                degradedToCpuFallback = degradedToCpuFallback,
                workerPid = pid ?: cached.workerPid
            )
        }
        val caps = launchedCapabilities
        GpuProcessTelemetrySnapshot(
            executionMode = caps?.executionMode ?: GpuExecutionMode.UNAVAILABLE,
            backendKind = caps?.backendKind ?: activeBackendKind,
            adapterName = caps?.adapterName ?: "Unavailable",
            gpuDeviceType = caps?.gpuDeviceType ?: GpuDeviceType.OTHER,
            sharedHandleMode = caps?.sharedHandleMode ?: GpuSharedHandleMode.IN_MEMORY,
            estimatedVramBytes = caps?.estimatedVramBytes ?: 0L,
            epochId = epochCounter.load(),
            crashCount = crashCount,
            restartCount = restartCount,
            degradedToCpuFallback = degradedToCpuFallback,
            workerPid = pid
        )
    }

    suspend fun pingWatchdog(): Boolean {
        val (engine, handle, wdClient, running) = lock.withLock {
            WatchdogCheckSnapshot(
                engine = serviceEngine,
                handle = subprocessHandle,
                watchdogClient = watchdogClient,
                running = runningFlag.load() && (subprocessHandle?.isAlive() ?: (transport?.isServerRunning == true))
            )
        }
        if (!running || (engine == null && handle == null)) {
            simulateCrash("Watchdog detected dead GPU service")
            return false
        }
        if (handle != null) {
            val ok = try {
                wdClient?.ping() == true
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                false
            }
            if (!ok) {
                simulateCrash("Watchdog ping failed for GPU subprocess")
                return false
            }
            val refreshed = try {
                wdClient?.fetchTelemetry()
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                null
            }
            if (refreshed != null) {
                lock.withLock {
                    latestTelemetry = refreshed
                }
            }
            return true
        }
        val pingResp = engine!!.handleMessage(
            GpuProcessIpcMessage(
                id = 0L,
                type = GpuProcessPacketTypes.PING,
                clientId = "__watchdog__",
                authToken = authToken
            )
        )
        if (pingResp.type != GpuProcessPacketTypes.RES_OK || pingResp.error != null) {
            simulateCrash("Watchdog ping failed: ${pingResp.error ?: "unknown"}")
            return false
        }
        return true
    }

    /**
     * Simulates or handles a GPU process crash / TDR, advancing [epochId], escalating backend
     * fallback (`VULKAN` -> `ANGLE_GLES` -> `SWIFTSHADER` -> `CPU_FALLBACK`), degrading cleanly
     * when crash restarts exceed [GpuProcessConfig.maxCrashRestarts], and broadcasting
     * `gpu.evt.contextLost` to all attached clients.
     */
    suspend fun simulateCrash(reason: String = "Simulated GPU process crash / TDR"): GpuContextLostEvent {
        val snapshot = lock.withLock {
            val now = nowMsProvider()
            recentCrashTimestamps.addLast(now)
            while (recentCrashTimestamps.isNotEmpty() && now - recentCrashTimestamps.first() > config.crashWindowMs) {
                recentCrashTimestamps.removeFirst()
            }

            crashCount++
            restartCount++
            lastCrashReason = reason

            val newEpoch = epochCounter.fetchAndAdd(1L) + 1L
            activeBackendKind = escalateBackendAfterCrashLocked(recentCrashTimestamps.size)

            stopTransportAndEngineLocked()
            authToken = generateAuthToken256Bit()
            startLocked(newEpoch)

            val ev = GpuContextLostEvent(
                epochId = newEpoch,
                reason = reason,
                backendKind = activeBackendKind,
                degradedToCpuFallback = degradedToCpuFallback,
                restartCount = restartCount
            )
            RecoverySnapshot(
                event = ev,
                clients = attachedClients.values.toList(),
                transport = transport,
                endpoint = transport?.resolvedEndpoint ?: endpointName,
                runtimeDir = activeRuntimeDir,
                authToken = authToken
            )
        }

        for (client in snapshot.clients) {
            client.notifyContextLost(snapshot.event)
            val newTransport = snapshot.transport
            if (newTransport != null) {
                if (client.connect(newTransport, snapshot.endpoint, snapshot.authToken, snapshot.runtimeDir)) {
                    try {
                        client.createContext()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (err: Error) {
                        throw err
                    } catch (_: Exception) {
                        // Per-client context re-creation after epoch loss is best-effort.
                    }
                }
            }
        }
        return snapshot.event
    }

    fun shutdown() {
        val clients = lock.withLock {
            val copy = attachedClients.values.toList()
            attachedClients.clear()
            stopTransportAndEngineLocked()
            copy
        }
        for (client in clients) {
            client.close()
        }
    }

    private fun startLocked(epoch: Long): GpuProcessCapabilities {
        val forceSw = forceSoftwareForEngine ||
            degradedToCpuFallback ||
            activeBackendKind == GpuProcessBackendKind.SWIFTSHADER ||
            activeBackendKind == GpuProcessBackendKind.CPU_FALLBACK

        val tr = transportFactory()
        val seq = ++launchSequence
        val channelName = "genericui-gpu-${PlatformGpuProcessSupport.currentProcessId() ?: 0L}-$epoch-$seq"

        if (PlatformGpuProcessLauncher.shouldLaunchSubprocess(config, tr)) {
            tr.close()
            val launched = PlatformGpuProcessLauncher.launchSubprocess(
                config = config,
                endpointName = channelName,
                authToken = authToken,
                epochId = epoch,
                backendKind = activeBackendKind,
                forceSoftwareCompute = forceSw,
                useInMemorySurfaces = useInMemorySurfaces
            )
            subprocessHandle = launched.handle
            watchdogClient = launched.watchdogClient
            transport = launched.clientTransport
            endpointName = launched.endpointName
            activeRuntimeDir = launched.runtimeDir
            launchedCapabilities = launched.capabilities
            latestTelemetry = null
            serviceEngine = null
            runningFlag.store(true)
            return launched.capabilities
        }

        val engine = GpuServiceEngine(
            expectedAuthToken = authToken,
            epochId = epoch,
            backendKind = activeBackendKind,
            forceSoftwareCompute = forceSw,
            useInMemorySurfaces = useInMemorySurfaces || tr is InMemoryGpuProcessTransport,
            workerPid = PlatformGpuProcessSupport.currentProcessId(),
            onEvent = { targetClientId, event ->
                if (targetClientId != null) {
                    tr.sendEventToClient(targetClientId, event)
                } else {
                    tr.broadcastEvent(event)
                }
            },
            nowMsProvider = nowMsProvider
        )
        engine.updateSupervisionStats(crashCount, restartCount, degradedToCpuFallback)

        val started = tr.startServer(channelName) { req ->
            engine.handleMessage(req)
        }
        if (!started) {
            engine.shutdown()
            tr.close()
            throw IllegalStateException("Failed to start GPU process IPC server on '$channelName'")
        }
        endpointName = tr.resolvedEndpoint ?: channelName
        activeRuntimeDir = ""
        transport = tr
        serviceEngine = engine
        subprocessHandle = null
        watchdogClient = null
        launchedCapabilities = engine.capabilities
        latestTelemetry = null
        runningFlag.store(true)
        return engine.capabilities
    }

    private fun stopTransportAndEngineLocked() {
        runningFlag.store(false)
        watchdogClient?.close()
        watchdogClient = null
        subprocessHandle?.kill()
        subprocessHandle = null
        serviceEngine?.shutdown()
        serviceEngine = null
        transport?.close()
        transport = null
        launchedCapabilities = null
        latestTelemetry = null
        activeRuntimeDir = ""
    }

    private fun escalateBackendAfterCrashLocked(crashesInWindow: Int): GpuProcessBackendKind {
        if (crashesInWindow > config.maxCrashRestarts.coerceAtLeast(1)) {
            degradedToCpuFallback = true
            return GpuProcessBackendKind.CPU_FALLBACK
        }
        return when (activeBackendKind) {
            GpuProcessBackendKind.VULKAN -> when {
                config.allowAngleFallback -> GpuProcessBackendKind.ANGLE_GLES
                config.allowSoftwareFallback -> GpuProcessBackendKind.SWIFTSHADER
                else -> {
                    degradedToCpuFallback = true
                    GpuProcessBackendKind.CPU_FALLBACK
                }
            }
            GpuProcessBackendKind.ANGLE_GLES -> if (config.allowSoftwareFallback) {
                GpuProcessBackendKind.SWIFTSHADER
            } else {
                degradedToCpuFallback = true
                GpuProcessBackendKind.CPU_FALLBACK
            }
            GpuProcessBackendKind.SWIFTSHADER, GpuProcessBackendKind.CPU_FALLBACK -> {
                degradedToCpuFallback = true
                GpuProcessBackendKind.CPU_FALLBACK
            }
        }
    }

    private data class AttachSnapshot(
        val transport: GpuProcessTransport?,
        val endpoint: String,
        val runtimeDir: String,
        val authToken: String
    )

    private data class WatchdogCheckSnapshot(
        val engine: GpuServiceEngine?,
        val handle: GpuSubprocessHandle?,
        val watchdogClient: GpuProcessClient?,
        val running: Boolean
    )

    private data class RecoverySnapshot(
        val event: GpuContextLostEvent,
        val clients: List<GpuProcessClient>,
        val transport: GpuProcessTransport?,
        val endpoint: String,
        val runtimeDir: String,
        val authToken: String
    )

    companion object {
        val shared: GpuProcessManager by lazy {
            GpuProcessManager(
                transportFactory = {
                    if (PlatformGpuProcessTransportFactory.isIpcSupported) {
                        PlatformGpuProcessTransportFactory.createTransport()
                    } else {
                        InMemoryGpuProcessTransport()
                    }
                }
            )
        }

        fun generateAuthToken256Bit(): String {
            val bytes = PlatformGpuProcessSupport.secureRandomBytes(32)
            val hexChars = "0123456789abcdef"
            val out = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val b = bytes[i].toInt() and 0xFF
                out[i * 2] = hexChars[b ushr 4]
                out[i * 2 + 1] = hexChars[b and 0x0F]
            }
            return out.concatToString()
        }

        private fun initialBackendFor(cfg: GpuProcessConfig): GpuProcessBackendKind = when {
            cfg.preferHardwareVulkan -> GpuProcessBackendKind.VULKAN
            cfg.allowAngleFallback -> GpuProcessBackendKind.ANGLE_GLES
            cfg.allowSoftwareFallback -> GpuProcessBackendKind.SWIFTSHADER
            else -> GpuProcessBackendKind.CPU_FALLBACK
        }
    }
}
