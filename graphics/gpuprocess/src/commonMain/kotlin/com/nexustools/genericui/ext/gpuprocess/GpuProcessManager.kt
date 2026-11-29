package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.random.Random

/**
 * Singleton-capable GPU process supervisor managing startup, 256-bit auth token provisioning,
 * watchdog ping monitoring, crash/TDR recovery with backend escalation (`VULKAN` -> `ANGLE_GLES`
 * -> `SWIFTSHADER` -> `CPU_FALLBACK`), and epoch notifications to attached clients.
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
    private var endpointName: String = "genericui-gpu"

    val isRunning: Boolean
        get() = runningFlag.load() && transport?.isServerRunning == true

    val epochId: Long
        get() = epochCounter.load()

    val activeTransport: GpuProcessTransport?
        get() = lock.withLock { transport }

    val resolvedEndpoint: String?
        get() = lock.withLock { transport?.resolvedEndpoint ?: endpointName }

    val activeExecutionMode: GpuExecutionMode
        get() = lock.withLock {
            serviceEngine?.capabilities?.executionMode ?: GpuExecutionMode.UNAVAILABLE
        }

    val activeAdapterName: String
        get() = lock.withLock {
            serviceEngine?.capabilities?.adapterName ?: "Unavailable"
        }

    fun configure(newConfig: GpuProcessConfig) {
        lock.withLock {
            config = newConfig
            if (!runningFlag.load()) {
                activeBackendKind = initialBackendFor(newConfig)
            }
        }
    }

    fun ensureStarted(): GpuProcessCapabilities {
        return lock.withLock {
            if (runningFlag.load() && serviceEngine != null && transport?.isServerRunning == true) {
                return@withLock serviceEngine!!.capabilities
            }
            startLocked(epochCounter.load())
        }
    }

    suspend fun attachClient(clientId: String): GpuProcessClient {
        ensureStarted()
        val client = lock.withLock {
            attachedClients.getOrPut(clientId) { GpuProcessClient(clientId) }
        }
        val currentTransport = lock.withLock { transport }
            ?: throw IllegalStateException("GPU process transport unavailable")
        val endpoint = lock.withLock { transport?.resolvedEndpoint ?: endpointName }
        if (!client.isAuthenticated) {
            val ok = client.connect(
                transport = currentTransport,
                endpointName = endpoint,
                authToken = authToken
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
        serviceEngine?.telemetrySnapshot() ?: GpuProcessTelemetrySnapshot(
            executionMode = GpuExecutionMode.UNAVAILABLE,
            backendKind = activeBackendKind,
            epochId = epochCounter.load(),
            crashCount = crashCount,
            restartCount = restartCount,
            degradedToCpuFallback = degradedToCpuFallback
        )
    }

    suspend fun pingWatchdog(): Boolean {
        val engine = lock.withLock { serviceEngine }
        if (engine == null || !isRunning) {
            simulateCrash("Watchdog detected dead GPU service")
            return false
        }
        val pingResp = engine.handleMessage(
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
        val (event, clientsSnapshot, newTransport, newEndpoint, newToken) = lock.withLock {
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
            val clients = attachedClients.values.toList()
            val tr = transport
            val ep = tr?.resolvedEndpoint ?: endpointName
            RecoverySnapshot(ev, clients, tr, ep, authToken)
        }

        for (client in clientsSnapshot) {
            client.notifyContextLost(event)
            if (newTransport != null) {
                if (client.connect(newTransport, newEndpoint, newToken)) {
                    try {
                        client.createContext()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        return event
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

    fun resetForTests() {
        shutdown()
        lock.withLock {
            epochCounter.store(1L)
            crashCount = 0
            restartCount = 0
            degradedToCpuFallback = false
            lastCrashReason = null
            recentCrashTimestamps.clear()
            config = GpuProcessConfig()
            activeBackendKind = initialBackendFor(config)
            authToken = generateAuthToken256Bit()
        }
    }

    private fun startLocked(epoch: Long): GpuProcessCapabilities {
        val forceSw = forceSoftwareForEngine ||
            degradedToCpuFallback ||
            activeBackendKind == GpuProcessBackendKind.SWIFTSHADER ||
            activeBackendKind == GpuProcessBackendKind.CPU_FALLBACK

        val tr = transportFactory()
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

        val channelName = "genericui-gpu-${PlatformGpuProcessSupport.currentProcessId() ?: 0L}-$epoch"
        val started = tr.startServer(channelName) { req ->
            engine.handleMessage(req)
        }
        if (!started) {
            engine.shutdown()
            tr.close()
            throw IllegalStateException("Failed to start GPU process IPC server on '$channelName'")
        }
        endpointName = tr.resolvedEndpoint ?: channelName
        transport = tr
        serviceEngine = engine
        runningFlag.store(true)
        return engine.capabilities
    }

    private fun stopTransportAndEngineLocked() {
        runningFlag.store(false)
        serviceEngine?.shutdown()
        serviceEngine = null
        transport?.close()
        transport = null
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

    private data class RecoverySnapshot(
        val event: GpuContextLostEvent,
        val clients: List<GpuProcessClient>,
        val transport: GpuProcessTransport?,
        val endpoint: String,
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
            val bytes = Random.Default.nextBytes(32)
            val hexChars = "0123456789abcdef"
            val out = CharArray(64)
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
