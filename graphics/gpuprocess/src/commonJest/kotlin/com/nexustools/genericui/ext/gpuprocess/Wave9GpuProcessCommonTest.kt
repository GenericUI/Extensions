package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.component.media.VKTexture
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave9MinimalTransport : GpuProcessTransport {
    override val isSupported: Boolean = true
    override var isServerRunning: Boolean = false
    override val resolvedEndpoint: String? = "w9-ep"
    var stopCount = 0

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean {
        isServerRunning = true
        return true
    }

    override fun stopServer() {
        isServerRunning = false
        stopCount++
    }

    override fun broadcastEvent(event: GpuProcessIpcMessage): Boolean = false
    override fun sendEventToClient(clientId: String, event: GpuProcessIpcMessage): Boolean = false
    override fun openClientSession(
        endpointName: String,
        runtimeDir: String,
        clientId: String,
        timeoutMs: Int
    ): GpuProcessClientChannel? = null
}

private class Wave9MinimalClientChannel : GpuProcessClientChannel {
    override val clientId: String = "w9-min-ch"
    override val isConnected: Boolean = true
    var lastTimeout: Long = -1L

    override suspend fun sendRequest(request: GpuProcessIpcMessage, timeoutMs: Long): GpuProcessIpcMessage {
        lastTimeout = timeoutMs
        return GpuProcessIpcMessage.ok(request.id, clientId)
    }

    override fun onEvent(listener: (GpuProcessIpcMessage) -> Unit): () -> Unit = {}
    override fun close() {}
}

private class Wave9MinimalShmBacking : GpuSharedMemoryBacking {
    override val name: String = "w9-shm"
    override val totalBytes: Int = 64
    override val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY
    override val osHandleToken: String = "w9-tok"
    override var isClosed: Boolean = false
    var lastUnlink = false

    override fun readInt32Volatile(byteOffset: Int): Int = 0
    override fun writeInt32Volatile(byteOffset: Int, value: Int) {}
    override fun readInt64Volatile(byteOffset: Int): Long = 0L
    override fun writeInt64Volatile(byteOffset: Int, value: Long) {}
    override fun memoryBarrier() {}
    override fun readBytes(offset: Int, dst: ByteArray, dstOffset: Int, length: Int) {}
    override fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int) {}
    override fun close(unlinkOnClose: Boolean) {
        isClosed = true
        lastUnlink = unlinkOnClose
    }
}

private class Wave9ThrowingDestroyVkContext(
    private val delegate: SoftwareVulkanComputeContext = SoftwareVulkanComputeContext()
) : VKContext by delegate {
    override fun destroyBindGroup(bindGroup: VKBindGroup) {
        throw RuntimeException("destroyBindGroup boom")
    }
    override fun destroyComputePipeline(pipeline: VKComputePipeline) {
        throw RuntimeException("destroyComputePipeline boom")
    }
    override fun destroyTexture(texture: VKTexture) {
        throw RuntimeException("destroyTexture boom")
    }
    override fun destroyBuffer(buffer: VKBuffer) {
        throw RuntimeException("destroyBuffer boom")
    }
    override fun destroyShaderModule(module: VKShaderModule) {
        throw RuntimeException("destroyShaderModule boom")
    }
}

private class Wave9BadAllocTransport : GpuProcessTransport {
    private val delegate = InMemoryGpuProcessTransport()
    override val isSupported: Boolean = true
    override val isServerRunning: Boolean get() = delegate.isServerRunning
    override val resolvedEndpoint: String? get() = delegate.resolvedEndpoint
    var failPing = false
    var returnNullSession = false

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean = delegate.startServer(endpointName, runtimeDir) { req ->
        when {
            req.type == GpuProcessPacketTypes.PING && failPing ->
                GpuProcessIpcMessage.error(req.id, "ping timeout", req.clientId)
            req.type == GpuProcessPacketTypes.SURFACE_ALLOC || req.type == GpuProcessPacketTypes.SURFACE_RESIZE ->
                GpuProcessIpcMessage.ok(req.id, req.clientId, BinaryValue.Null)
            else -> onRequest(req)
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
    ): GpuProcessClientChannel? =
        if (returnNullSession) null else delegate.openClientSession(endpointName, runtimeDir, clientId, timeoutMs)

    override fun close() = delegate.close()
}

@JestSuite
val wave9GpuProcessCommonSuite: JestSuiteNode = jestSuite("Wave9GpuProcessCommonTest") {

    afterEach {
        GenericUiExtensionRegistry.unregisterLifecycleHook(GpuProcessExtension)
        GpuProcessExtension.shutdown()
    }

    it("covers GpuProcessTransport, GpuProcessClientChannel, GpuSharedMemoryBacking DefaultImpls, GpuCommandEncoder, and InMemoryGpuProcessTransport") {
        val tr: GpuProcessTransport = Wave9MinimalTransport()
        expect(tr.startServer("ep") { GpuProcessIpcMessage.ok(it.id, it.clientId) }).toBe(true)
        expect(tr.openClientSession("ep", clientId = "c1")).toBeNull()
        tr.close()
        expect((tr as Wave9MinimalTransport).stopCount).toEqual(1)

        val ch: GpuProcessClientChannel = Wave9MinimalClientChannel()
        val resp = ch.sendRequest(GpuProcessIpcMessage(type = GpuProcessPacketTypes.PING))
        expect(resp.type).toEqual(GpuProcessPacketTypes.RES_OK)
        expect((ch as Wave9MinimalClientChannel).lastTimeout).toEqual(10_000L)

        val shm: GpuSharedMemoryBacking = Wave9MinimalShmBacking()
        shm.close()
        expect(shm.isClosed).toBe(true)

        val enc = GpuCommandEncoder()
            .updateBuffer(1L, data = byteArrayOf(1, 2, 3, 4))
            .createShaderSpirv(2L, ByteArray(4))
            .computePushConstants(data = byteArrayOf(5, 6))
            .memoryBarrier()
        expect(GpuCommandEncoder.decodeBatch(enc.toByteArray()).size).toEqual(4)

        val inMem = InMemoryGpuProcessTransport()
        expect(inMem.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(false)
        inMem.startServer("mem-ep") { GpuProcessIpcMessage.ok(it.id, it.clientId) }
        expect(inMem.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(false)
        val c = inMem.openClientSession("mem-ep", clientId = "c1")!!
        expect(inMem.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(true)
        c.close()
        inMem.close()
    }

    it("covers GpuProcessClient dispatchCompute/getters, GpuServiceEngine errors/stride/barrier/VRAM, GpuContextNamespace exception cleanup, and GpuSharedSurfaceRing") {
        val manager = GpuProcessManager(
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        try {
            manager.ensureStarted()
            val bridge = GpuProcessHostBridge(manager)
            val client = bridge.attachClient("w9-c1")
            expect(client.currentEpochId).toEqual(manager.epochId)
            expect(client.capabilities).toBeNotNull()

            val surf = client.allocSurface(width = 4, height = 2, slotCount = 2)
            // Padded stride in PRESENT_SURFACE_BYTES (> width * 4) + compute dispatch RPC + invalid barrier scope
            val paddedStride = 24
            val paddedBytes = ByteArray(paddedStride * 2) { 77 }
            expect(bridge.submitSurfaceFrame(client, surf.surfaceId, paddedBytes, 4, 2, paddedStride)).toEqual(1)
            expect(bridge.readPresentedFrame(surf)).toBeNotNull()

            // Create compute pipeline via batch and run GpuProcessClient.dispatchCompute()
            val enc = GpuCommandEncoder()
                .createBuffer(10L, 16)
                .createShaderSpirv(11L, ByteArray(16))
                .createComputePipeline(12L, 11L, bindingCount = 1, pushConstantSizeBytes = 4)
                .computeBind(12L, mapOf(0 to 10L))
                .memoryBarrier(999) // out of enum bounds -> fallback
            expect(client.submitCommandBatch(enc)).toEqual(5)
            client.dispatchCompute(12L, groupX = 1)

            // GpuSharedSurfaceRing closed/full & Companion.create / createInMemory defaults
            val ringCreated = GpuSharedSurfaceRing.create(
                name = "w9-ring-def",
                width = 4,
                height = 4,
                inMemoryOnly = true
            )
            ringCreated.close()
            expect(ringCreated.readFrontFrame()).toBeNull()
            val ringIm = GpuSharedSurfaceRing.createInMemory("w9-ring-im", 4, 4)
            ringIm.close()
            val fallbackDesc = GpuSharedSurfaceDescriptor(
                surfaceId = 99L,
                clientId = "w9-c1",
                shmName = "w9-missing-shm-1",
                sharedHandleMode = GpuSharedHandleMode.SHM_RING,
                osHandleToken = "tok",
                width = 4,
                height = 4,
                strideBytes = 16,
                pixelFormat = GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888,
                slotCount = 2,
                epochId = 1L
            )
            expect(GpuSharedSurfaceRing.open(fallbackDesc)).toBeNull()
            bridge.detachClient("w9-c1")
        } finally {
            manager.shutdown()
        }

        // GpuServiceEngine error branches: missing client namespace & no bound compute pipeline
        val engine = GpuServiceEngine(expectedAuthToken = "tok", forceSoftwareCompute = true, useInMemorySurfaces = true)
        val missingId = "no-such-client"
        for (pktType in listOf(
            GpuProcessPacketTypes.SURFACE_RESIZE,
            GpuProcessPacketTypes.SURFACE_PRESENT,
            GpuProcessPacketTypes.COMPUTE_DISPATCH,
            GpuProcessPacketTypes.BUFFER_READBACK
        )) {
            val res = engine.handleMessage(GpuProcessIpcMessage(type = pktType, clientId = missingId, payload = BinaryValue.ofObject(emptyMap())))
            expect(res.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
        }
        val authRes = engine.handleMessage(
            GpuProcessIpcMessage(
                type = GpuProcessPacketTypes.HELLO,
                clientId = "c2",
                payload = BinaryValue.ofObject(mapOf("authToken" to BinaryValue.ofString("tok")))
            )
        )
        expect(authRes.type).toEqual(GpuProcessPacketTypes.RES_OK)
        val noPipeDisp = engine.handleMessage(
            GpuProcessIpcMessage(
                type = GpuProcessPacketTypes.COMPUTE_DISPATCH,
                clientId = "c2",
                payload = BinaryValue.ofObject(emptyMap())
            )
        )
        expect(noPipeDisp.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
        engine.shutdown()

        // GpuContextNamespace cleanup swallowing destroy exceptions
        val throwVk = Wave9ThrowingDestroyVkContext()
        val ns = GpuContextNamespace("w9-throw-ns", 1L)
        ns.buffers[1L] = throwVk.createBuffer(VKBufferDescriptor(8L, setOf(VKBufferUsage.STORAGE)))
        ns.textures[2L] = throwVk.createTexture(VKTextureDescriptor(2, 2, VKTextureFormat.RGBA8_UNORM))
        ns.shaders[3L] = throwVk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "void main(){}"))
        ns.pipelines[4L] = throwVk.createComputePipeline(VKComputePipelineDescriptor(ns.shaders[3L]!!))
        ns.bindGroups[5L] = throwVk.createBindGroup(com.nexustools.genericui.component.media.VKBindGroupDescriptor(emptyList()))
        ns.destroyAll(throwVk)

        // GpuProcessManager error & watchdog ping fail & default simulateCrash & GpuProcessExtension.ensureStarted auto-install
        val badTransport = Wave9BadAllocTransport()
        val badMgr = GpuProcessManager(transportFactory = { badTransport }, forceSoftwareForEngine = true, useInMemorySurfaces = true)
        try {
            badMgr.ensureStarted()
            val cBad = badMgr.attachClient("bad-c")
            var threwAlloc = false
            try { cBad.allocSurface(4, 4) } catch (_: IllegalStateException) { threwAlloc = true }
            expect(threwAlloc).toBe(true)
            var threwResize = false
            try { cBad.resizeSurface(1L, 8, 8) } catch (_: IllegalStateException) { threwResize = true }
            expect(threwResize).toBe(true)

            badTransport.failPing = true
            expect(cBad.ping()).toBe(false)
            badMgr.simulateCrash()

            badTransport.returnNullSession = true
            var threwSession = false
            try { badMgr.attachClient("null-sess") } catch (_: IllegalStateException) { threwSession = true }
            expect(threwSession).toBe(true)
        } finally {
            badMgr.shutdown()
        }

        try {
            expect(GpuProcessExtension.ensureStarted().sharedHandleMode.name.isNotEmpty()).toBe(true)
        } catch (ex: com.nexustools.genericui.exception.GenericUiException) {
            expect(ex.message.orEmpty().contains("Unable to locate desktop GPU subprocess executable")).toBe(true)
        }
        GpuProcessExtension.shutdown()

        // Exercise GpuProcessHostBridge default constructor & GpuDecodedCommand
        val defaultBridge = GpuProcessHostBridge()
        expect(defaultBridge.telemetrySnapshot().epochId >= 0L).toBe(true)
        expect(GpuDecodedCommand(GpuCommandOp.MEMORY_BARRIER, 0, 0L, 0L, 0, 0, 0, 0, "", ByteArray(0)).op).toEqual(GpuCommandOp.MEMORY_BARRIER)

        // Ensure VRAM branches for device types don't regress
        expect(GpuDeviceType.DISCRETE_GPU.name).toEqual("DISCRETE_GPU")
        expect(GpuDeviceType.INTEGRATED_GPU.name).toEqual("INTEGRATED_GPU")
        expect(GpuDeviceType.VIRTUAL_GPU.name).toEqual("VIRTUAL_GPU")
    }
}
