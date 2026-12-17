package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference

@JestSuite
val gpuProcessJvmCoverageSuite: JestSuiteNode = jestSuite("GpuProcessJvmCoverageTest") {

    it("covers GpuPlatformSurfaceBridge non-existent open, volatile RW, byte RW, and close paths", timeoutMs = 15_000L) {
        val uniqueName = "jvm-bridge-cov-${System.nanoTime()}"
        expect(GpuPlatformSurfaceBridge.openSharedMemoryBacking("missing-$uniqueName", 256)).toBeNull()

        val backing = GpuPlatformSurfaceBridge.createSharedMemoryBacking(uniqueName, 256)
        try {
            backing.writeInt32Volatile(0, 0x12345678)
            backing.writeInt64Volatile(8, 0x0102030405060708L)
            backing.memoryBarrier()
            expect(backing.readInt32Volatile(0)).toEqual(0x12345678)
            expect(backing.readInt64Volatile(8)).toEqual(0x0102030405060708L)

            val payload = byteArrayOf(11, 22, 33, 44)
            backing.writeBytes(16, payload, 0, payload.size)
            val readBack = ByteArray(4)
            backing.readBytes(16, readBack, 0, readBack.size)
            expect(readBack.toList()).toEqual(payload.toList())

            val reopened = GpuPlatformSurfaceBridge.openSharedMemoryBacking(uniqueName, 256)
            expect(reopened).toBeNotNull()
            expect(reopened!!.readInt32Volatile(0)).toEqual(0x12345678)
            reopened.close(unlinkOnClose = false)
        } finally {
            backing.close(unlinkOnClose = true)
        }
        expect(GpuPlatformSurfaceBridge.openSharedMemoryBacking(uniqueName, 256)).toBeNull()
        expect(PlatformGpuProcessSupport.currentProcessId()).toBeNotNull()
    }

    it("covers KNodeGpuProcessTransport sendEventToClient, broadcastEvent, error handling, and closed channel", timeoutMs = 15_000L) {
        val runtimeDir = Files.createTempDirectory("gpu-knode-cov-").toFile()
        val transport = KNodeGpuProcessTransport()
        try {
            val endpoint = "gpu-knode-cov-${System.nanoTime()}"
            expect(transport.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(false)
            expect(transport.sendEventToClient("c1", GpuProcessIpcMessage(type = "evt"))).toBe(false)

            val started = transport.startServer(endpoint, runtimeDir.absolutePath) { req ->
                if (req.type == "boom") {
                    throw IllegalStateException("server-boom")
                }
                GpuProcessIpcMessage.ok(req.id, req.clientId)
            }
            expect(started).toBe(true)
            expect(transport.resolvedEndpoint).toBeNotNull()

            val clientChannel = transport.openClientSession(
                endpointName = endpoint,
                runtimeDir = runtimeDir.absolutePath,
                clientId = "knode-c1",
                timeoutMs = 5_000
            )
            expect(clientChannel).toBeNotNull()

            val events = mutableListOf<GpuProcessIpcMessage>()
            val unbind = clientChannel!!.onEvent { events.add(it) }

            val okReply = clientChannel.sendRequest(GpuProcessIpcMessage(type = GpuProcessPacketTypes.PING, clientId = "knode-c1"))
            expect(okReply.type).toEqual(GpuProcessPacketTypes.RES_OK)

            val errReply = clientChannel.sendRequest(GpuProcessIpcMessage(type = "boom", clientId = "knode-c1"))
            expect(errReply.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
            expect(errReply.error).toEqual("server-boom")

            expect(transport.sendEventToClient("knode-c1", GpuProcessIpcMessage(type = "targeted-evt", clientId = "knode-c1"))).toBe(true)
            expect(transport.broadcastEvent(GpuProcessIpcMessage(type = "broadcast-evt"))).toBe(true)

            var waited = 0
            while (events.size < 2 && waited < 40) {
                delay(25L)
                waited++
            }
            expect(events.size >= 2).toBe(true)
            unbind()

            clientChannel.close()
            val closedReply = clientChannel.sendRequest(GpuProcessIpcMessage(type = GpuProcessPacketTypes.PING))
            expect(closedReply.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
        } finally {
            transport.close()
            runtimeDir.deleteRecursively()
        }
    }

    it("covers GpuProcessMain CLI argument validation, startup, IPC handshake, and clean shutdown", timeoutMs = 20_000L) {
        var missingEndpointThrew = false
        try {
            GpuProcessMain.main(emptyArray())
        } catch (_: IllegalArgumentException) {
            missingEndpointThrew = true
        }
        expect(missingEndpointThrew).toBe(true)

        val runtimeDir = Files.createTempDirectory("gpu-main-cov-").toFile()
        val endpoint = "gpu-main-${System.nanoTime()}"
        val token = GpuProcessManager.generateAuthToken256Bit()
        val threadFailure = AtomicReference<Exception?>(null)
        val serverThread = Thread({
            try {
                GpuProcessMain.main(
                    arrayOf(
                        "--ipc-channel=$endpoint",
                        "--runtime-dir=${runtimeDir.absolutePath}",
                        "--auth-token=$token",
                        "--software-only"
                    )
                )
            } catch (t: Exception) {
                threadFailure.set(t)
            }
        }, "GpuProcessMain-TestThread").apply {
            isDaemon = true
            start()
        }

        val clientTransport = KNodeGpuProcessTransport()
        val client = GpuProcessClient("main-test-client")
        try {
            var connected = false
            for (attempt in 0 until 80) {
                if (client.connect(clientTransport, endpoint, token, runtimeDir.absolutePath, timeoutMs = 1_000)) {
                    connected = true
                    break
                }
                delay(50L)
            }
            expect(connected).toBe(true)
            expect(client.ping()).toBe(true)
            val desc = client.allocSurface(4, 4)
            expect(desc.width).toEqual(4)

            val shutdownChannel = clientTransport.openClientSession(endpoint, runtimeDir.absolutePath, "main-test-client", 2_000)!!
            val shutdownReply = shutdownChannel.sendRequest(
                GpuProcessIpcMessage(
                    type = GpuProcessPacketTypes.SHUTDOWN,
                    clientId = "main-test-client",
                    authToken = token
                )
            )
            expect(shutdownReply.type).toEqual(GpuProcessPacketTypes.RES_OK)
            shutdownChannel.close()
            serverThread.join(5_000L)
            expect(serverThread.isAlive).toBe(false)
            expect(threadFailure.get()).toBeNull()
        } finally {
            client.close()
            clientTransport.close()
            runtimeDir.deleteRecursively()
        }
    }
}
