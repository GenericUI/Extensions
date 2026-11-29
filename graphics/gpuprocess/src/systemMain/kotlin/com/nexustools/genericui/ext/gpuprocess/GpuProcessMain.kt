package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.ipc.IpcExtension
import kotlinx.coroutines.delay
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
        var softwareOnly = false

        for (arg in args) {
            when {
                arg.startsWith("--ipc-endpoint=") -> ipcEndpoint = arg.substringAfter("--ipc-endpoint=")
                arg.startsWith("--ipc-channel=") -> ipcEndpoint = arg.substringAfter("--ipc-channel=")
                arg.startsWith("--runtime-dir=") -> runtimeDir = arg.substringAfter("--runtime-dir=")
                arg.startsWith("--auth-token=") -> authToken = arg.substringAfter("--auth-token=")
                arg == "--software-only" -> softwareOnly = true
            }
        }

        if (ipcEndpoint.isBlank()) {
            throw IllegalArgumentException(
                "GpuProcessMain requires --ipc-endpoint or --ipc-channel CLI argument"
            )
        }

        IpcExtension.registerProviders()

        val transport = KNodeGpuProcessTransport()
        val engine = GpuServiceEngine(
            expectedAuthToken = authToken,
            epochId = 1L,
            backendKind = if (softwareOnly) GpuProcessBackendKind.SWIFTSHADER else GpuProcessBackendKind.VULKAN,
            forceSoftwareCompute = softwareOnly,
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

        try {
            runBlocking {
                while (!engine.isShutdown && transport.isServerRunning) {
                    delay(50L)
                }
            }
        } finally {
            engine.shutdown()
            transport.close()
        }
    }
}
