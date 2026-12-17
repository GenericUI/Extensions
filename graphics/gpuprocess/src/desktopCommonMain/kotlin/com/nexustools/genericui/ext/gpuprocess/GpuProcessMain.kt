package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import kotlinx.coroutines.runBlocking
import kotlin.jvm.JvmStatic

/**
 * Isolated GPU process entry point shared by Native Desktop (`${baseName}-gpu` executable) and
 * JVM Swing (`GeneratedSwingGpuProcessMain`).
 */
object GpuProcessMain {

    @JvmStatic
    fun main(args: Array<String>) {
        var ipcEndpoint = ""
        var runtimeDir = ""
        var authToken = ""
        var readyEndpoint = ""
        var softwareOnly = false
        var inMemorySurfaces = false
        var epochId = 1L
        var explicitBackend: GpuProcessBackendKind? = null

        for (arg in args) {
            when {
                arg.startsWith("--ipc-endpoint=") -> ipcEndpoint = arg.substringAfter("--ipc-endpoint=")
                arg.startsWith("--ipc-channel=") -> ipcEndpoint = arg.substringAfter("--ipc-channel=")
                arg.startsWith("--runtime-dir=") -> runtimeDir = arg.substringAfter("--runtime-dir=")
                arg.startsWith("--auth-token=") -> authToken = arg.substringAfter("--auth-token=")
                arg.startsWith("--ready-endpoint=") -> readyEndpoint = arg.substringAfter("--ready-endpoint=")
                arg.startsWith("--epoch=") -> epochId = arg.substringAfter("--epoch=").toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                arg.startsWith("--backend=") -> explicitBackend = GpuProcessBackendKind.entries.firstOrNull {
                    it.name == arg.substringAfter("--backend=")
                }
                arg == "--software-only" -> softwareOnly = true
                arg == "--in-memory-surfaces" -> inMemorySurfaces = true
            }
        }

        if (ipcEndpoint.isBlank()) {
            throw IllegalArgumentException(
                "GpuProcessMain requires --ipc-endpoint or --ipc-channel CLI argument"
            )
        }

        IpcExtension.registerProviders()

        val resolvedBackend = explicitBackend
            ?: if (softwareOnly) GpuProcessBackendKind.SWIFTSHADER else GpuProcessBackendKind.VULKAN
        val transport = KNodeGpuProcessTransport()
        val engine = GpuServiceEngine(
            expectedAuthToken = authToken,
            epochId = epochId,
            backendKind = resolvedBackend,
            forceSoftwareCompute = softwareOnly ||
                resolvedBackend == GpuProcessBackendKind.SWIFTSHADER ||
                resolvedBackend == GpuProcessBackendKind.CPU_FALLBACK,
            useInMemorySurfaces = inMemorySurfaces,
            workerPid = PlatformGpuProcessSupport.currentProcessId(),
            onEvent = { targetClientId, event ->
                if (targetClientId != null) {
                    transport.sendEventToClient(targetClientId, event)
                } else {
                    transport.broadcastEvent(event)
                }
            }
        )

        val started = transport.startServer(
            endpointName = ipcEndpoint,
            runtimeDir = runtimeDir
        ) { req ->
            engine.handleMessage(req)
        }
        if (!started) {
            engine.shutdown()
            throw IllegalStateException("GpuProcessMain failed to start IPC server at '$ipcEndpoint'")
        }

        if (readyEndpoint.isNotBlank()) {
            val readyAddr = IpcChannelAddress.resolveDesktopEndpoint(readyEndpoint, runtimeDir)
            val readyConn = IpcClient.connect(readyAddr, timeoutMs = 2_000)
                ?: run {
                    engine.shutdown()
                    transport.close()
                    throw IllegalStateException("GpuProcessMain failed to signal readiness at '$readyEndpoint'")
                }
            try {
                readyConn.sendPacket(
                    IpcPacket(
                        id = 1L,
                        type = "gpu.ipc.ready",
                        channel = ipcEndpoint,
                        payload = BinaryValue.ofBoolean(true)
                    )
                )
            } finally {
                readyConn.close()
            }
        }

        try {
            runBlocking {
                engine.awaitShutdown()
            }
        } finally {
            engine.shutdown()
            transport.close()
        }
    }
}
