package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class FailingStartGpuTransport : GpuProcessTransport {
    override val isSupported: Boolean = true
    override val isServerRunning: Boolean = false
    override val resolvedEndpoint: String? = null
    var closedCount: Int = 0

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean = false

    override fun stopServer() {}
    override fun broadcastEvent(event: GpuProcessIpcMessage): Boolean = false
    override fun sendEventToClient(clientId: String, event: GpuProcessIpcMessage): Boolean = false
    override fun openClientSession(
        endpointName: String,
        runtimeDir: String,
        clientId: String,
        timeoutMs: Int
    ): GpuProcessClientChannel? = null

    override fun close() {
        closedCount++
    }
}

private class ThrowingClientChannel(
    override val clientId: String
) : GpuProcessClientChannel {
    override var isConnected: Boolean = true
    var closed: Boolean = false
    private var listener: ((GpuProcessIpcMessage) -> Unit)? = null

    override suspend fun sendRequest(request: GpuProcessIpcMessage, timeoutMs: Long): GpuProcessIpcMessage {
        return GpuProcessIpcMessage.error(request.id, "synthetic error", clientId)
    }

    override fun onEvent(listener: (GpuProcessIpcMessage) -> Unit): () -> Unit {
        this.listener = listener
        return { this.listener = null }
    }

    fun emit(event: GpuProcessIpcMessage) {
        listener?.invoke(event)
    }

    override fun close() {
        closed = true
        isConnected = false
    }
}

@JestSuite
val gpuProcessCoverageExpansionSuite: JestSuiteNode = jestSuite("GpuProcessCoverageExpansionTest") {

    afterEach {
        GenericUiExtensionRegistry.setExtensionProperty(GpuProcessConfig.KEY_DESKTOP_BINARY_BASE_NAME, null)
        GenericUiExtensionRegistry.setExtensionProperty(GpuProcessConfig.KEY_SWING_MAIN_CLASS, null)
        GenericUiExtensionRegistry.unregisterLifecycleHook(GpuProcessExtension)
        GpuProcessExtension.shutdown()
    }

    it("resolves GpuProcessConfig binary names and swing main class across explicit, registry, and default paths") {
        val defaultCfg = GpuProcessConfig()
        expect(defaultCfg.resolveDesktopBinaryBaseName()).toEqual(GpuProcessConfig.DEFAULT_DESKTOP_BINARY_BASE_NAME)
        expect(defaultCfg.resolveSwingMainClass()).toEqual(GpuProcessConfig.DEFAULT_SWING_MAIN_CLASS)

        GenericUiExtensionRegistry.setExtensionProperty(GpuProcessConfig.KEY_DESKTOP_BINARY_BASE_NAME, "  custom-gpu-bin ")
        GenericUiExtensionRegistry.setExtensionProperty(GpuProcessConfig.KEY_SWING_MAIN_CLASS, " com.example.GpuMain ")
        expect(defaultCfg.resolveDesktopBinaryBaseName()).toEqual("custom-gpu-bin")
        expect(defaultCfg.resolveSwingMainClass()).toEqual("com.example.GpuMain")

        val explicitCfg = GpuProcessConfig(
            desktopBinaryBaseName = " explicit-bin ",
            swingMainClass = " com.explicit.Main "
        )
        expect(explicitCfg.resolveDesktopBinaryBaseName()).toEqual("explicit-bin")
        expect(explicitCfg.resolveSwingMainClass()).toEqual("com.explicit.Main")
    }

    it("verifies data models equals, hashCode, and BinaryValue edge fallbacks") {
        val cmd1 = GpuDecodedCommand(
            op = GpuCommandOp.CREATE_BUFFER,
            flags = 1,
            resourceId = 10L,
            secondaryId = 20L,
            arg0 = 100,
            arg1 = 200,
            arg2 = 300,
            arg3 = 400,
            label = "buf",
            payload = byteArrayOf(1, 2, 3)
        )
        val cmd2 = cmd1.copy(payload = byteArrayOf(1, 2, 3))
        val cmdDiff = cmd1.copy(payload = byteArrayOf(1, 2, 4))
        expect(cmd1 == cmd1).toBe(true)
        expect(cmd1 == cmd2).toBe(true)
        expect(cmd1.hashCode()).toEqual(cmd2.hashCode())
        expect(cmd1 == cmdDiff).toBe(false)
        expect(cmd1.equals("not-a-cmd")).toBe(false)
        expect(cmd1.copy(op = GpuCommandOp.DESTROY_BUFFER) == cmd1).toBe(false)
        expect(cmd1.copy(flags = 9) == cmd1).toBe(false)
        expect(cmd1.copy(resourceId = 99L) == cmd1).toBe(false)
        expect(cmd1.copy(secondaryId = 99L) == cmd1).toBe(false)
        expect(cmd1.copy(arg0 = 99) == cmd1).toBe(false)
        expect(cmd1.copy(arg1 = 99) == cmd1).toBe(false)
        expect(cmd1.copy(arg2 = 99) == cmd1).toBe(false)
        expect(cmd1.copy(arg3 = 99) == cmd1).toBe(false)
        expect(cmd1.copy(label = "other") == cmd1).toBe(false)

        val snap1 = GpuFrontFrameSnapshot(
            frameSeq = 5L,
            width = 4,
            height = 4,
            strideBytes = 16,
            pixelFormat = GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888,
            epochId = 2L,
            dirtyRects = listOf(GpuDirtyRect(0, 0, 2, 2)),
            pixels = byteArrayOf(7, 8, 9, 10)
        )
        val snap2 = snap1.copy(pixels = byteArrayOf(7, 8, 9, 10))
        expect(snap1 == snap1).toBe(true)
        expect(snap1 == snap2).toBe(true)
        expect(snap1.hashCode()).toEqual(snap2.hashCode())
        expect(snap1.equals("nope")).toBe(false)
        expect(snap1.copy(frameSeq = 6L) == snap1).toBe(false)
        expect(snap1.copy(width = 8) == snap1).toBe(false)
        expect(snap1.copy(height = 8) == snap1).toBe(false)
        expect(snap1.copy(strideBytes = 32) == snap1).toBe(false)
        expect(snap1.copy(pixelFormat = 2) == snap1).toBe(false)
        expect(snap1.copy(epochId = 3L) == snap1).toBe(false)
        expect(snap1.copy(dirtyRects = emptyList()) == snap1).toBe(false)
        expect(snap1.copy(pixels = byteArrayOf(1, 2, 3, 4)) == snap1).toBe(false)

        val lost = GpuContextLostEvent(
            epochId = 7L,
            reason = "TDR timeout",
            backendKind = GpuProcessBackendKind.ANGLE_GLES,
            degradedToCpuFallback = true,
            restartCount = 2
        )
        val lostEncoded = lost.toBinaryValue()
        expect(GpuContextLostEvent.fromBinaryValue(lostEncoded)).toEqual(lost)
        expect(GpuContextLostEvent.fromBinaryValue(null)).toBeNull()
        expect(GpuContextLostEvent.fromBinaryValue(BinaryValue.ofObject(mapOf("epochId" to BinaryValue.ofInt64(-1L))))).toBeNull()
        val unknownLost = GpuContextLostEvent.fromBinaryValue(
            BinaryValue.ofObject(
                mapOf(
                    "epochId" to BinaryValue.ofInt64(1L),
                    "backendKind" to BinaryValue.ofString("NO_SUCH_BACKEND")
                )
            )
        )
        expect(unknownLost!!.backendKind).toEqual(GpuProcessBackendKind.CPU_FALLBACK)

        val capsDefaults = GpuProcessCapabilities.fromBinaryValue(
            BinaryValue.ofObject(
                mapOf(
                    "executionMode" to BinaryValue.ofString("BOGUS"),
                    "backendKind" to BinaryValue.ofString("BOGUS"),
                    "gpuDeviceType" to BinaryValue.ofString("BOGUS"),
                    "sharedHandleMode" to BinaryValue.ofString("BOGUS")
                )
            )
        )
        expect(capsDefaults.executionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
        expect(capsDefaults.backendKind).toEqual(GpuProcessBackendKind.CPU_FALLBACK)
        expect(capsDefaults.gpuDeviceType).toEqual(GpuDeviceType.OTHER)
        expect(capsDefaults.sharedHandleMode).toEqual(GpuSharedHandleMode.IN_MEMORY)
        expect(GpuProcessCapabilities.fromBinaryValue(BinaryValue.Null)).toEqual(GpuProcessCapabilities())

        val telSnap = GpuProcessTelemetrySnapshot(
            executionMode = GpuExecutionMode.SOFTWARE,
            backendKind = GpuProcessBackendKind.SWIFTSHADER,
            adapterName = "Swift",
            gpuDeviceType = GpuDeviceType.CPU,
            sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
            estimatedVramBytes = 123L,
            fps = 59.5,
            epochId = 4L,
            crashCount = 1,
            restartCount = 1,
            activeClientCount = 2,
            activeSurfaceCount = 3,
            totalFramesPresented = 10L,
            degradedToCpuFallback = true,
            workerPid = 999L
        )
        expect(GpuProcessTelemetrySnapshot.fromBinaryValue(telSnap.toBinaryValue())).toEqual(telSnap)
        expect(GpuProcessTelemetrySnapshot.fromBinaryValue(BinaryValue.Null)).toEqual(GpuProcessTelemetrySnapshot())
        val telFallbacks = GpuProcessTelemetrySnapshot.fromBinaryValue(
            BinaryValue.ofObject(
                mapOf(
                    "executionMode" to BinaryValue.ofString("X"),
                    "backendKind" to BinaryValue.ofString("X"),
                    "gpuDeviceType" to BinaryValue.ofString("X"),
                    "sharedHandleMode" to BinaryValue.ofString("X"),
                    "workerPid" to BinaryValue.Null
                )
            )
        )
        expect(telFallbacks.workerPid).toBeNull()
        expect(telFallbacks.executionMode).toEqual(GpuExecutionMode.UNAVAILABLE)

        val descInvalid = GpuSharedSurfaceDescriptor.fromBinaryValue(
            BinaryValue.ofObject(
                mapOf(
                    "surfaceId" to BinaryValue.ofInt64(5L),
                    "shmName" to BinaryValue.ofString("ring-5"),
                    "sharedHandleMode" to BinaryValue.ofString("UNKNOWN_MODE")
                )
            )
        )
        expect(descInvalid!!.sharedHandleMode).toEqual(GpuSharedHandleMode.IN_MEMORY)

        val ipcErr = GpuProcessIpcMessage.error(9L, "boom")
        expect(ipcErr.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
        expect(ipcErr.error).toEqual("boom")
        expect(GpuProcessIpcMessage.ok(9L).type).toEqual(GpuProcessPacketTypes.RES_OK)
        expect(ipcErr.equals("str")).toBe(false)
        expect(ipcErr == ipcErr.copy(id = 10L)).toBe(false)
    }

    it("covers GpuCommandEncoder validation, reset, dynamic capacity growth, and decodeBatch error guards") {
        val enc = GpuCommandEncoder(initialCapacity = 32)
        val bigData = ByteArray(512) { (it and 0x7F).toByte() }
        enc.updateBuffer(bufferId = 1L, offsetBytes = 4, data = bigData)
            .computePushConstants(offsetBytes = 2, data = byteArrayOf(1, 2, 3, 4))
            .createComputePipeline(pipelineId = 2L, shaderId = 3L)
            .computeDispatch(groupX = 4)
        expect(enc.commandCount).toEqual(4)
        val bytes = enc.toByteArray()
        expect(GpuCommandEncoder.decodeBatch(bytes).size).toEqual(4)

        enc.reset()
        expect(enc.commandCount).toEqual(0)
        expect(GpuCommandEncoder.decodeBatch(enc.toByteArray()).size).toEqual(0)

        var badDim = false
        try {
            enc.presentSurfaceBytes(1L, byteArrayOf(1, 2, 3, 4), width = 0, height = 1)
        } catch (_: IllegalArgumentException) {
            badDim = true
        }
        expect(badDim).toBe(true)

        var badStride = false
        try {
            enc.presentSurfaceBytes(1L, byteArrayOf(1, 2, 3, 4), width = 2, height = 2, strideBytes = 4)
        } catch (_: IllegalArgumentException) {
            badStride = true
        }
        expect(badStride).toBe(true)

        var badPlane = false
        try {
            enc.uploadTexturePlane(1L, planeIndex = -1, width = 2, height = 2, planeBytes = byteArrayOf(1))
        } catch (_: IllegalArgumentException) {
            badPlane = true
        }
        expect(badPlane).toBe(true)

        var badPlaneDim = false
        try {
            enc.uploadTexturePlane(1L, planeIndex = 0, width = 0, height = 2, planeBytes = byteArrayOf(1))
        } catch (_: IllegalArgumentException) {
            badPlaneDim = true
        }
        expect(badPlaneDim).toBe(true)

        var badPlaneStride = false
        try {
            enc.uploadTexturePlane(1L, planeIndex = 0, width = 4, height = 2, strideBytes = 2, planeBytes = byteArrayOf(1))
        } catch (_: IllegalArgumentException) {
            badPlaneStride = true
        }
        expect(badPlaneStride).toBe(true)

        var shortThrew = false
        try {
            GpuCommandEncoder.decodeBatch(ByteArray(4))
        } catch (_: IllegalArgumentException) {
            shortThrew = true
        }
        expect(shortThrew).toBe(true)

        val badHeader = ByteArray(16)
        var badHeaderThrew = false
        try {
            GpuCommandEncoder.decodeBatch(badHeader)
        } catch (_: IllegalArgumentException) {
            badHeaderThrew = true
        }
        expect(badHeaderThrew).toBe(true)

        val corruptCount = ByteArray(16)
        GpuCommandEncoder.writeIntLE(corruptCount, 0, GpuCommandEncoder.MAGIC)
        GpuCommandEncoder.writeIntLE(corruptCount, 4, GpuCommandEncoder.FORMAT_VERSION)
        GpuCommandEncoder.writeIntLE(corruptCount, 8, 1)
        GpuCommandEncoder.writeIntLE(corruptCount, 12, 16)
        var truncatedThrew = false
        try {
            GpuCommandEncoder.decodeBatch(corruptCount)
        } catch (_: IllegalArgumentException) {
            truncatedThrew = true
        }
        expect(truncatedThrew).toBe(true)

        val badDeclaredSize = corruptCount.copyOf()
        GpuCommandEncoder.writeIntLE(badDeclaredSize, 12, 999)
        var badSizeThrew = false
        try {
            GpuCommandEncoder.decodeBatch(badDeclaredSize)
        } catch (_: IllegalArgumentException) {
            badSizeThrew = true
        }
        expect(badSizeThrew).toBe(true)

        val unknownOpcodeBuf = ByteArray(16 + 42)
        GpuCommandEncoder.writeIntLE(unknownOpcodeBuf, 0, GpuCommandEncoder.MAGIC)
        GpuCommandEncoder.writeIntLE(unknownOpcodeBuf, 4, GpuCommandEncoder.FORMAT_VERSION)
        GpuCommandEncoder.writeIntLE(unknownOpcodeBuf, 8, 1)
        GpuCommandEncoder.writeIntLE(unknownOpcodeBuf, 12, unknownOpcodeBuf.size)
        unknownOpcodeBuf[16] = 0x7F.toByte()
        var unknownOpThrew = false
        try {
            GpuCommandEncoder.decodeBatch(unknownOpcodeBuf)
        } catch (_: IllegalArgumentException) {
            unknownOpThrew = true
        }
        expect(unknownOpThrew).toBe(true)

        val badBoundsBuf = ByteArray(16 + 42)
        GpuCommandEncoder.writeIntLE(badBoundsBuf, 0, GpuCommandEncoder.MAGIC)
        GpuCommandEncoder.writeIntLE(badBoundsBuf, 4, GpuCommandEncoder.FORMAT_VERSION)
        GpuCommandEncoder.writeIntLE(badBoundsBuf, 8, 1)
        GpuCommandEncoder.writeIntLE(badBoundsBuf, 12, badBoundsBuf.size)
        badBoundsBuf[16] = GpuCommandOp.CREATE_BUFFER.opcode.toByte()
        GpuCommandEncoder.writeIntLE(badBoundsBuf, 16 + 38, 500)
        var badBoundsThrew = false
        try {
            GpuCommandEncoder.decodeBatch(badBoundsBuf)
        } catch (_: IllegalArgumentException) {
            badBoundsThrew = true
        }
        expect(badBoundsThrew).toBe(true)
    }

    it("covers GpuSharedSurfaceRing, InMemoryGpuSharedMemoryBacking, and GpuContextNamespace edge cases") {
        val ring = GpuSharedSurfaceRing.createInMemory(
            name = "cov-ring-1",
            width = 2,
            height = 2,
            slotCount = 3
        )
        try {
            val dirty = listOf(GpuDirtyRect(0, 0, 1, 1), GpuDirtyRect(1, 1, 1, 1))
            val seq = ring.writeBackSlotAndPresent(ByteArray(16) { 0x2A }, dirtyRects = dirty, epochId = 9L)
            expect(seq).toEqual(1L)
            val snap = ring.readFrontFrame()
            expect(snap).toBeNotNull()
            expect(snap!!.dirtyRects.size).toEqual(2)
            expect(snap.epochId).toEqual(9L)

            val desc = GpuSharedSurfaceDescriptor(
                surfaceId = 1L,
                clientId = "c",
                shmName = "cov-ring-1",
                sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
                width = 2,
                height = 2,
                strideBytes = 8,
                slotCount = 3
            )
            val reopened = GpuSharedSurfaceRing.open(desc)
            expect(reopened).toBeNotNull()
            reopened!!.close()
        } finally {
            ring.close()
        }
        expect(ring.readFrontFrame()).toBeNull()
        expect(
            GpuSharedSurfaceRing.open(
                GpuSharedSurfaceDescriptor(
                    surfaceId = 99L,
                    clientId = "c",
                    shmName = "cov-ring-missing",
                    sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
                    width = 2,
                    height = 2,
                    strideBytes = 8
                )
            )
        ).toBeNull()

        val corruptMem = InMemoryGpuSharedMemoryBacking.createOrReplace("cov-ring-corrupt", 512)
        try {
            corruptMem.writeInt32Volatile(0, GpuSharedSurfaceRing.MAGIC)
            corruptMem.writeInt32Volatile(4, GpuSharedSurfaceRing.VERSION)
            corruptMem.writeInt32Volatile(8, 0) // invalid width
            val invalid = GpuSharedSurfaceRing.open(
                GpuSharedSurfaceDescriptor(
                    surfaceId = 1L,
                    clientId = "c",
                    shmName = "cov-ring-corrupt",
                    sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
                    width = 2,
                    height = 2,
                    strideBytes = 8
                )
            )
            expect(invalid).toBeNull()
        } finally {
            corruptMem.close(unlinkOnClose = true)
        }

        val ns = GpuContextNamespace("ns-client", 1L)
        var missingBuf = false
        try { ns.requireBuffer(1L) } catch (_: IllegalArgumentException) { missingBuf = true }
        expect(missingBuf).toBe(true)
        var missingTex = false
        try { ns.requireTexture(1L) } catch (_: IllegalArgumentException) { missingTex = true }
        expect(missingTex).toBe(true)
        var missingShader = false
        try { ns.requireShader(1L) } catch (_: IllegalArgumentException) { missingShader = true }
        expect(missingShader).toBe(true)
        var missingPipe = false
        try { ns.requirePipeline(1L) } catch (_: IllegalArgumentException) { missingPipe = true }
        expect(missingPipe).toBe(true)
        var missingSurf = false
        try { ns.requireSurface(1L) } catch (_: IllegalArgumentException) { missingSurf = true }
        expect(missingSurf).toBe(true)

        val vk = GpuComputeFactory.createComputeContext(forceSoftware = true)
        try {
            val buf = vk.createBuffer(VKBufferDescriptor(64L, setOf(VKBufferUsage.STORAGE)))
            ns.buffers[1L] = buf
            ns.bufferSizes[1L] = 64
            ns.textureDimensions[2L] = 4 to 4
            expect(ns.estimatedResourceBytes()).toEqual(64L + 64L)
            ns.destroyAll(vk)
            expect(ns.estimatedResourceBytes()).toEqual(0L)
        } finally {
            PlatformGpuProcessSupport.closeComputeContext(vk)
        }
    }

    it("covers InMemoryGpuProcessTransport, GpuProcessClient, GpuServiceEngine, GpuProcessManager, and GpuProcessExtension", timeoutMs = 15_000L) {
        val transport = InMemoryGpuProcessTransport()
        expect(transport.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(false)
        expect(transport.sendEventToClient("missing", GpuProcessIpcMessage(type = "evt"))).toBe(false)
        expect(transport.openClientSession("ep", clientId = "c1")).toBeNull()

        transport.startServer("ep-test") { req ->
            if (req.type == "throw") throw IllegalStateException("handler boom")
            GpuProcessIpcMessage.ok(req.id, req.clientId)
        }
        expect(transport.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(false)
        val ch1 = transport.openClientSession("ep-test", clientId = "c1")!!
        val errReply = ch1.sendRequest(GpuProcessIpcMessage(type = "throw"))
        expect(errReply.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
        expect(errReply.error).toEqual("handler boom")
        transport.close()
        val disconnectedReply = ch1.sendRequest(GpuProcessIpcMessage(type = "ping"))
        expect(disconnectedReply.type).toEqual(GpuProcessPacketTypes.RES_ERROR)

        val disconnectedClient = GpuProcessClient("off")
        expect(disconnectedClient.ping()).toBe(false)
        var disconnectedThrew = false
        try { disconnectedClient.destroyContext() } catch (_: IllegalStateException) { disconnectedThrew = true }
        expect(disconnectedThrew).toBe(true)

        val syntheticCh = ThrowingClientChannel("syn")
        val synClient = GpuProcessClient("syn")
        synClient.attachChannel(syntheticCh)
        var sawLost: GpuContextLostEvent? = null
        var sawFrame: GpuFramePresentedEvent? = null
        var sawTel: GpuProcessTelemetrySnapshot? = null
        synClient.onContextLost = { sawLost = it }
        synClient.onFramePresented = { sawFrame = it }
        synClient.onTelemetry = { sawTel = it }
        syntheticCh.emit(
            GpuProcessIpcMessage(
                type = GpuProcessPacketTypes.EVT_CONTEXT_LOST,
                payload = GpuContextLostEvent(2L, "lost", GpuProcessBackendKind.CPU_FALLBACK, true, 1).toBinaryValue()
            )
        )
        syntheticCh.emit(
            GpuProcessIpcMessage(
                type = GpuProcessPacketTypes.EVT_FRAME_PRESENTED,
                payload = BinaryValue.ofObject(
                    mapOf(
                        "surfaceId" to BinaryValue.ofInt64(1L),
                        "frameSeq" to BinaryValue.ofInt64(3L),
                        "epochId" to BinaryValue.ofInt64(2L),
                        "width" to BinaryValue.ofInt(8),
                        "height" to BinaryValue.ofInt(8)
                    )
                )
            )
        )
        syntheticCh.emit(
            GpuProcessIpcMessage(
                type = GpuProcessPacketTypes.EVT_TELEMETRY,
                payload = GpuProcessTelemetrySnapshot(epochId = 2L).toBinaryValue()
            )
        )
        expect(sawLost!!.epochId).toEqual(2L)
        expect(sawFrame!!.frameSeq).toEqual(3L)
        expect(sawTel!!.epochId).toEqual(2L)
        val replaceCh = ThrowingClientChannel("syn")
        synClient.attachChannel(replaceCh)
        expect(syntheticCh.closed).toBe(true)
        synClient.close()

        val failingManager = GpuProcessManager(transportFactory = { FailingStartGpuTransport() })
        var startFailed = false
        try {
            failingManager.ensureStarted()
        } catch (_: IllegalStateException) {
            startFailed = true
        }
        expect(startFailed).toBe(true)

        var fakeNow = 1000L
        val mgr = GpuProcessManager(
            initialConfig = GpuProcessConfig(preferHardwareVulkan = false, allowAngleFallback = true, allowSoftwareFallback = true, maxCrashRestarts = 2),
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true,
            nowMsProvider = { fakeNow }
        )
        try {
            expect(mgr.activeExecutionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
            expect(mgr.activeAdapterName).toEqual("Unavailable")
            expect(mgr.telemetrySnapshot().executionMode).toEqual(GpuExecutionMode.UNAVAILABLE)

            // Watchdog on stopped service triggers simulateCrash recovery
            expect(mgr.pingWatchdog()).toBe(false)
            expect(mgr.crashCount).toEqual(1)
            expect(mgr.lastCrashReason).toBeNotNull()

            val client = mgr.attachClient("tab-cov")
            expect(mgr.pingWatchdog()).toBe(true)

            val surf = client.allocSurface(4, 4, surfaceId = 10L)
            val resized = client.resizeSurface(surf.surfaceId, 8, 8)
            expect(resized.width).toEqual(8)
            expect(resized.height).toEqual(8)

            val enc = GpuCommandEncoder()
                .createBuffer(1L, 32)
                .destroyBuffer(1L)
                .createTexture(2L, 4, 4)
                .uploadTexturePlane(2L, planeIndex = 1, width = 4, height = 4, strideBytes = 8, planeBytes = ByteArray(8 * 4))
                .uploadTexturePlane(2L, planeIndex = 0, width = 4, height = 4, strideBytes = 20, planeBytes = ByteArray(20 * 4))
                .destroyTexture(2L)
            val executed = client.submitCommandBatch(enc)
            expect(executed).toEqual(6)

            val tel = client.fetchTelemetry()
            expect(tel.activeClientCount).toEqual(1)

            val extClient = GpuProcessClient("ext-client")
            mgr.registerExternalClient(extClient)
            mgr.detachClient("ext-client")
            client.destroyContext()

            // Escalation paths
            fakeNow += 500L
            mgr.simulateCrash("crash-2")
            fakeNow += 500L
            val ev3 = mgr.simulateCrash("crash-3-over-limit")
            expect(ev3.degradedToCpuFallback).toBe(true)
            expect(ev3.backendKind).toEqual(GpuProcessBackendKind.CPU_FALLBACK)

            mgr.shutdown()
        } finally {
            mgr.shutdown()
        }

        val noFallbackMgr = GpuProcessManager(
            initialConfig = GpuProcessConfig(preferHardwareVulkan = true, allowAngleFallback = false, allowSoftwareFallback = false),
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        try {
            val noFallbackEv = noFallbackMgr.simulateCrash("no-fallback")
            expect(noFallbackEv.backendKind).toEqual(GpuProcessBackendKind.CPU_FALLBACK)
        } finally {
            noFallbackMgr.shutdown()
        }

        // GpuProcessExtension lifecycle
        GpuProcessExtension.shutdown()
        GpuProcessExtension.install(GpuProcessConfig(preferHardwareVulkan = false, allowAngleFallback = false))
        expect(GpuProcessExtension.isEnabled).toBe(true)
        try {
            val extCaps = GpuProcessExtension.ensureStarted()
            expect(extCaps.backendKind).toEqual(GpuProcessBackendKind.SWIFTSHADER)
            expect(GpuProcessExtension.activeEpochId).toBeGreaterThan(0L)
            expect(GpuProcessExtension.activeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(GpuProcessExtension.activeAdapterName.isNotEmpty()).toBe(true)
            expect(GpuProcessExtension.telemetrySnapshot().epochId).toEqual(GpuProcessExtension.activeEpochId)
        } catch (ex: com.nexustools.genericui.exception.GenericUiException) {
            // Native test runner binary does not package a companion `-gpu` executable;
            // failing fast with GenericUiException is the required desktop subprocess contract.
            expect(ex.message.orEmpty().contains("Unable to locate desktop GPU subprocess executable")).toBe(true)
        }
        GpuProcessExtension.onAppShutdown(null)
    }
}
