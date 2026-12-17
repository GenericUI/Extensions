package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.system.io.KNodeIoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private class Wave13CustomTransport : GpuProcessTransport {
    override val isSupported: Boolean = true
    override var isServerRunning: Boolean = false
    override var resolvedEndpoint: String? = null
    var lastStartRuntimeDir: String = ""
    var lastClientRuntimeDir: String = ""
    var lastClientTimeout: Int = -1
    var stopServerCalls: Int = 0

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean {
        isServerRunning = true
        resolvedEndpoint = endpointName
        lastStartRuntimeDir = runtimeDir
        return true
    }

    override fun stopServer() {
        stopServerCalls++
        isServerRunning = false
    }

    override fun broadcastEvent(event: GpuProcessIpcMessage): Boolean = isServerRunning
    override fun sendEventToClient(clientId: String, event: GpuProcessIpcMessage): Boolean = isServerRunning

    override fun openClientSession(
        endpointName: String,
        runtimeDir: String,
        clientId: String,
        timeoutMs: Int
    ): GpuProcessClientChannel {
        lastClientRuntimeDir = runtimeDir
        lastClientTimeout = timeoutMs
        return Wave13CustomClientChannel(clientId)
    }
}

private class Wave13CustomClientChannel(
    override val clientId: String
) : GpuProcessClientChannel {
    override var isConnected: Boolean = true
    var lastTimeoutMs: Long = -1L

    override suspend fun sendRequest(request: GpuProcessIpcMessage, timeoutMs: Long): GpuProcessIpcMessage {
        lastTimeoutMs = timeoutMs
        return GpuProcessIpcMessage.ok(request.id, clientId)
    }

    override fun onEvent(listener: (GpuProcessIpcMessage) -> Unit): () -> Unit = {}

    override fun close() {
        isConnected = false
    }
}

private class Wave13CustomBacking(
    override val name: String = "w13-custom-backing",
    override val totalBytes: Int = 4096,
    private val throwOnClose: Boolean = false,
    private val flapFrontSeq: Boolean = false
) : GpuSharedMemoryBacking {
    override val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY
    override val osHandleToken: String = "w13:$name"
    override var isClosed: Boolean = false
    var lastUnlinkOnClose: Boolean? = null
    private val bytes = ByteArray(totalBytes)
    private val seqCounter = AtomicLong(1L)

    override fun readInt32Volatile(byteOffset: Int): Int {
        if (byteOffset + 3 >= bytes.size) return 0
        return (bytes[byteOffset].toInt() and 0xFF) or
            ((bytes[byteOffset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[byteOffset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[byteOffset + 3].toInt() and 0xFF) shl 24)
    }

    override fun writeInt32Volatile(byteOffset: Int, value: Int) {
        if (byteOffset + 3 >= bytes.size) return
        bytes[byteOffset] = (value and 0xFF).toByte()
        bytes[byteOffset + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[byteOffset + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[byteOffset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    override fun readInt64Volatile(byteOffset: Int): Long {
        if (flapFrontSeq && byteOffset == 24) {
            return seqCounter.getAndIncrement()
        }
        var acc = 0L
        for (i in 0 until 8) {
            if (byteOffset + i >= bytes.size) break
            acc = acc or ((bytes[byteOffset + i].toLong() and 0xFFL) shl (i * 8))
        }
        return acc
    }

    override fun writeInt64Volatile(byteOffset: Int, value: Long) {
        for (i in 0 until 8) {
            if (byteOffset + i >= bytes.size) break
            bytes[byteOffset + i] = ((value ushr (i * 8)) and 0xFFL).toByte()
        }
    }

    override fun memoryBarrier() {}

    override fun readBytes(offset: Int, dst: ByteArray, dstOffset: Int, length: Int) {
        val safeLen = length.coerceAtMost(bytes.size - offset).coerceAtMost(dst.size - dstOffset)
        if (safeLen > 0) bytes.copyInto(dst, dstOffset, offset, offset + safeLen)
    }

    override fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int) {
        val safeLen = length.coerceAtMost(bytes.size - offset).coerceAtMost(src.size - srcOffset)
        if (safeLen > 0) src.copyInto(bytes, offset, srcOffset, srcOffset + safeLen)
    }

    override fun close(unlinkOnClose: Boolean) {
        lastUnlinkOnClose = unlinkOnClose
        isClosed = true
        if (throwOnClose) {
            throw IllegalStateException("close failure")
        }
    }
}

private class Wave13ContextCreateFailingTransport(
    private val failCreateContext: AtomicBoolean
) : GpuProcessTransport {
    private val delegate = InMemoryGpuProcessTransport()
    override val isSupported: Boolean get() = delegate.isSupported
    override val isServerRunning: Boolean get() = delegate.isServerRunning
    override val resolvedEndpoint: String? get() = delegate.resolvedEndpoint

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean = delegate.startServer(endpointName, runtimeDir) { req ->
        if (failCreateContext.get() && req.type == GpuProcessPacketTypes.CONTEXT_CREATE) {
            GpuProcessIpcMessage.error(req.id, "injected context create failure", req.clientId)
        } else {
            onRequest(req)
        }
    }

    override fun stopServer() = delegate.stopServer()
    override fun broadcastEvent(event: GpuProcessIpcMessage): Boolean = delegate.broadcastEvent(event)
    override fun sendEventToClient(clientId: String, event: GpuProcessIpcMessage): Boolean =
        delegate.sendEventToClient(clientId, event)

    override fun openClientSession(
        endpointName: String,
        runtimeDir: String,
        clientId: String,
        timeoutMs: Int
    ): GpuProcessClientChannel? = delegate.openClientSession(endpointName, runtimeDir, clientId, timeoutMs)
}

@JestSuite
val wave13GpuProcessCoverageSuite: JestSuiteNode = jestSuite("Wave13GpuProcessCoverageTest") {

    afterEach {
        GpuProcessExtension.shutdown()
    }

    it("covers interface default methods, GpuDecodedCommand, InMemoryGpuSharedMemoryBacking, GpuContextNamespace, and GpuSharedSurfaceRing", timeoutMs = 15_000L) {
        val transport: GpuProcessTransport = Wave13CustomTransport()
        expect(transport.startServer("ep-w13") { GpuProcessIpcMessage.ok(it.id, it.clientId) }).toBe(true)
        val channel: GpuProcessClientChannel = transport.openClientSession("ep-w13", clientId = "c-w13")!!
        val res = channel.sendRequest(GpuProcessIpcMessage(type = GpuProcessPacketTypes.PING))
        expect(res.type).toEqual(GpuProcessPacketTypes.RES_OK)
        channel.close()
        transport.close()
        expect(transport.isServerRunning).toBe(false)

        val defaultCmd = GpuDecodedCommand(op = GpuCommandOp.CREATE_BUFFER)
        expect(defaultCmd.arg0).toBe(0)
        expect(defaultCmd.label).toEqual("")
        expect(defaultCmd.payload.size).toBe(0)

        val inMemDefault = InMemoryGpuSharedMemoryBacking(name = "w13-inmem", totalBytes = 512)
        expect(inMemDefault.sharedHandleMode).toBe(GpuSharedHandleMode.IN_MEMORY)
        inMemDefault.close()

        val backing: GpuSharedMemoryBacking = Wave13CustomBacking(name = "w13-def-close", totalBytes = 256)
        backing.close()
        expect(backing.isClosed).toBe(true)

        // GpuSharedSurfaceRing createInMemory & GpuContextNamespace.destroyAll
        val ring1 = GpuSharedSurfaceRing.createInMemory(name = "w13-ring-1", width = 2, height = 2)
        val ring2 = GpuSharedSurfaceRing.createInMemory(name = "w13-ring-2", width = 2, height = 2)
        try {
            val frame = ring1.readFrontFrame()
            expect(frame).toBeNotNull()
            expect(frame!!.frameSeq).toBe(0L)
        } finally {
            ring1.close()
        }

        val ns = GpuContextNamespace(clientId = "ns-w13", contextId = 1L)
        ns.surfaces[2L] = GpuContextNamespace.SurfaceEntry(
            surfaceId = 2L,
            descriptor = GpuSharedSurfaceDescriptor(
                surfaceId = 2L,
                clientId = "ns-w13",
                shmName = "w13-ring-2",
                sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
                osHandleToken = "in-memory:w13-ring-2",
                width = 2,
                height = 2,
                strideBytes = 8,
                slotCount = 2
            ),
            ring = ring2
        )
        val swCtx = com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext()
        ns.destroyAll(swCtx)
        expect(ns.surfaces.isEmpty()).toBe(true)
    }

    it("covers GpuServiceEngine missing-context errors, GpuProcessManager watchdog failure, and crash-restart createContext failure", timeoutMs = 15_000L) {
        val token = "w13-token"
        val engine = GpuServiceEngine(
            expectedAuthToken = token,
            forceSoftwareCompute = true,
            useInMemorySurfaces = true
        )
        try {
            val hello = engine.handleMessage(
                GpuProcessIpcMessage(
                    id = 1L,
                    type = GpuProcessPacketTypes.HELLO,
                    clientId = "c-no-ctx",
                    authToken = token
                )
            )
            expect(hello.type).toEqual(GpuProcessPacketTypes.RES_OK)

            // SURFACE_RESIZE, SURFACE_PRESENT, BUFFER_READBACK before CONTEXT_CREATE -> "No GPU context"
            for (op in listOf(
                GpuProcessPacketTypes.SURFACE_RESIZE,
                GpuProcessPacketTypes.SURFACE_PRESENT,
                GpuProcessPacketTypes.BUFFER_READBACK
            )) {
                val errResp = engine.handleMessage(
                    GpuProcessIpcMessage(id = 2L, type = op, clientId = "c-no-ctx")
                )
                expect(errResp.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
            }
        } finally {
            engine.shutdown()
        }

        // GpuProcessManager.pingWatchdog() when engine has been shut down via SHUTDOWN IPC packet while transport stays running
        val wdManager = GpuProcessManager(
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        try {
            wdManager.ensureStarted()
            val transport = wdManager.activeTransport!!
            val ch = transport.openClientSession(wdManager.resolvedEndpoint!!, clientId = "wd-killer")!!
            val shut = ch.sendRequest(
                GpuProcessIpcMessage(type = GpuProcessPacketTypes.SHUTDOWN, clientId = "wd-killer", authToken = wdManager.authToken)
            )
            expect(shut.type).toEqual(GpuProcessPacketTypes.RES_OK)
            ch.close()

            expect(wdManager.pingWatchdog()).toBe(false)
            expect(wdManager.crashCount >= 1).toBe(true)
        } finally {
            wdManager.shutdown()
        }

        // GpuProcessManager.simulateCrash() where client.createContext() throws during restart
        val failCreateContext = AtomicBoolean(false)
        val crashManager = GpuProcessManager(
            transportFactory = { Wave13ContextCreateFailingTransport(failCreateContext) },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        try {
            crashManager.ensureStarted()
            val client = crashManager.attachClient("w13-reattach")
            expect(client.isAuthenticated).toBe(true)

            failCreateContext.set(true)
            val lostEv = crashManager.simulateCrash("injected crash")
            expect(lostEv.restartCount >= 1).toBe(true)
        } finally {
            crashManager.shutdown()
        }
    }

    it("covers KNodeGpuProcessTransport non-map fallback packets for request/response/event", timeoutMs = 20_000L) {
        IpcExtension.registerProviders()
        val runtimeDir = Files.createTempDirectory("gpu-knode-w13-").toFile()
        val cfg = IpcConfig(connectTimeoutMs = 5_000, maxPacketBytes = 1024 * 1024, pipeBufferSizeBytes = 16384)
        val knodeTransport = KNodeGpuProcessTransport(cfg)
        val rawServer = IpcServer()
        try {
            // 1) Raw IpcClient -> KNodeGpuProcessTransport server sending non-map payload PACKET_KIND_REQUEST
            val epServer = "gpu-knode-w13-srv-${System.nanoTime()}"
            expect(
                knodeTransport.startServer(epServer, runtimeDir.absolutePath) { req ->
                    GpuProcessIpcMessage.ok(req.id, req.clientId)
                }
            ).toBe(true)

            val srvAddr = IpcChannelAddress.resolveDesktopEndpoint(epServer, runtimeDir.absolutePath)
            val rawClient = IpcClient.connect(srvAddr, timeoutMs = 3_000, config = cfg)!!
            val replyLatch = CountDownLatch(1)
            val receivedReply = AtomicReference<IpcPacket?>(null)
            val disp = rawClient.onPacket { pkt ->
                receivedReply.set(pkt)
                replyLatch.countDown()
            }
            KNodeIoDispatcher.shared.submit {
                while (!rawClient.isClosed) {
                    try {
                        rawClient.receivePacket(50)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (rawClient.isClosed) break
                    }
                }
            }
            try {
                rawClient.sendPacket(
                    IpcPacket(
                        id = 55L,
                        type = "gpu.ipc.req",
                        channel = GpuProcessPacketTypes.PING,
                        payload = BinaryValue.ofInt(123)
                    )
                )
                expect(replyLatch.await(5, TimeUnit.SECONDS)).toBe(true)
                expect(receivedReply.get()).toBeNotNull()
            } finally {
                disp.dispose()
                rawClient.close()
                knodeTransport.stopServer()
            }

            // 2) KNodeGpuProcessTransport client -> raw IpcServer sending non-map response (error=null, error!=null) and non-map event
            val epRawSrv = "gpu-knode-w13-raw-${System.nanoTime()}"
            val reqCounter = AtomicInteger(0)
            expect(
                rawServer.start(epRawSrv, runtimeDir.absolutePath, cfg) { conn ->
                    conn.onPacket { pkt ->
                        val step = reqCounter.incrementAndGet()
                        if (step == 1) {
                            // First send a raw non-map event, then a raw non-map response with replyToId=null and error=null
                            conn.sendPacket(
                                IpcPacket(
                                    id = 88L,
                                    type = "gpu.ipc.evt",
                                    channel = "raw.evt",
                                    payload = BinaryValue.ofInt(7)
                                )
                            )
                            conn.sendPacket(
                                IpcPacket(
                                    id = pkt.id,
                                    type = "gpu.ipc.res",
                                    channel = "raw-c",
                                    payload = BinaryValue.ofInt(1),
                                    replyToId = null,
                                    error = null
                                )
                            )
                        } else {
                            // Second response with error != null and non-map payload
                            conn.sendPacket(
                                IpcPacket(
                                    id = pkt.id,
                                    type = "gpu.ipc.res",
                                    channel = "raw-c",
                                    payload = BinaryValue.ofInt(2),
                                    replyToId = pkt.id,
                                    error = "raw-error"
                                )
                            )
                        }
                    }
                    KNodeIoDispatcher.shared.submit {
                        while (!conn.isClosed) {
                            try {
                                conn.receivePacket(50)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                if (conn.isClosed) break
                            }
                        }
                    }
                }
            ).toBe(true)

            val ch = knodeTransport.openClientSession(epRawSrv, runtimeDir.absolutePath, "raw-c", timeoutMs = 3_000)!!
            val evtRef = AtomicReference<GpuProcessIpcMessage?>(null)
            val unsub = ch.onEvent { ev -> evtRef.set(ev) }
            try {
                val r1 = ch.sendRequest(GpuProcessIpcMessage(type = "raw-ping"), timeoutMs = 3_000L)
                expect(r1.type).toEqual(GpuProcessPacketTypes.RES_OK)
                delay(50L)
                expect(evtRef.get()?.type).toEqual("raw.evt")

                val r2 = ch.sendRequest(GpuProcessIpcMessage(type = "raw-ping-err"), timeoutMs = 3_000L)
                expect(r2.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
                expect(r2.error).toEqual("raw-error")
            } finally {
                unsub()
                ch.close()
            }
        } finally {
            rawServer.close()
            knodeTransport.close()
            runtimeDir.deleteRecursively()
        }
    }
}
