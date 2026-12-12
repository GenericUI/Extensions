package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun makeTestAxpySpirv(): ByteArray {
    val words = intArrayOf(
        0x07230203, 0x00010000, 0x00080000, 46, 0,
        (2 shl 16) or 17, 1,
        (3 shl 16) or 14, 0, 1,
        (6 shl 16) or 15, 5, 4, 0x6e69616d, 0x00000000, 19,
        (6 shl 16) or 16, 4, 17, 64, 1, 1,
        (4 shl 16) or 71, 19, 11, 28,
        (4 shl 16) or 71, 8, 6, 4,
        (5 shl 16) or 72, 9, 0, 35, 0,
        (4 shl 16) or 72, 9, 0, 24,
        (3 shl 16) or 71, 9, 3,
        (5 shl 16) or 72, 10, 0, 35, 0,
        (3 shl 16) or 71, 10, 3,
        (4 shl 16) or 71, 12, 34, 0,
        (4 shl 16) or 71, 12, 33, 0,
        (4 shl 16) or 71, 13, 34, 0,
        (4 shl 16) or 71, 13, 33, 1,
        (4 shl 16) or 71, 14, 34, 0,
        (4 shl 16) or 71, 14, 33, 2,
        (5 shl 16) or 72, 15, 0, 35, 0,
        (5 shl 16) or 72, 15, 1, 35, 4,
        (3 shl 16) or 71, 15, 2,
        (2 shl 16) or 19, 1,
        (3 shl 16) or 33, 2, 1,
        (4 shl 16) or 21, 3, 32, 0,
        (4 shl 16) or 21, 5, 32, 1,
        (3 shl 16) or 22, 6, 32,
        (4 shl 16) or 23, 7, 3, 3,
        (3 shl 16) or 29, 8, 6,
        (3 shl 16) or 30, 9, 8,
        (3 shl 16) or 30, 10, 8,
        (4 shl 16) or 32, 11, 2, 9,
        (4 shl 16) or 32, 20, 2, 10,
        (4 shl 16) or 32, 21, 2, 6,
        (4 shl 16) or 30, 15, 6, 3,
        (4 shl 16) or 32, 16, 9, 15,
        (4 shl 16) or 32, 22, 9, 6,
        (4 shl 16) or 32, 23, 9, 3,
        (4 shl 16) or 32, 17, 1, 7,
        (4 shl 16) or 32, 18, 1, 3,
        (2 shl 16) or 20, 24,
        (4 shl 16) or 43, 5, 25, 0,
        (4 shl 16) or 43, 5, 26, 1,
        (4 shl 16) or 43, 3, 27, 0,
        (4 shl 16) or 59, 11, 12, 2,
        (4 shl 16) or 59, 11, 13, 2,
        (4 shl 16) or 59, 20, 14, 2,
        (4 shl 16) or 59, 16, 28, 9,
        (4 shl 16) or 59, 17, 19, 1,
        (5 shl 16) or 54, 1, 4, 0, 2,
        (2 shl 16) or 248, 29,
        (5 shl 16) or 65, 18, 30, 19, 27,
        (4 shl 16) or 61, 3, 31, 30,
        (5 shl 16) or 65, 23, 32, 28, 26,
        (4 shl 16) or 61, 3, 33, 32,
        (5 shl 16) or 176, 24, 34, 31, 33,
        (3 shl 16) or 247, 36, 0,
        (4 shl 16) or 250, 34, 35, 36,
        (2 shl 16) or 248, 35,
        (6 shl 16) or 65, 21, 37, 12, 25, 31,
        (4 shl 16) or 61, 6, 38, 37,
        (5 shl 16) or 65, 22, 39, 28, 25,
        (4 shl 16) or 61, 6, 40, 39,
        (5 shl 16) or 133, 6, 41, 38, 40,
        (6 shl 16) or 65, 21, 42, 13, 25, 31,
        (4 shl 16) or 61, 6, 43, 42,
        (5 shl 16) or 129, 6, 44, 41, 43,
        (6 shl 16) or 65, 21, 45, 14, 25, 31,
        (3 shl 16) or 62, 45, 44,
        (2 shl 16) or 249, 36,
        (2 shl 16) or 248, 36,
        (1 shl 16) or 253,
        (1 shl 16) or 56
    )
    val out = ByteArray(words.size * 4)
    for (i in words.indices) {
        GpuCommandEncoder.writeIntLE(out, i * 4, words[i])
    }
    return out
}

@JestSuite
val gpuProcessServiceEngineAndIpcSuite: JestSuiteNode = jestSuite("GpuProcessServiceEngineAndIpcTest") {

    it("GpuProcessIpcMessage, Capabilities, Telemetry, and SharedSurfaceDescriptor round-trip BinaryValue", timeoutMs = 15_000L) {
        val msg = GpuProcessIpcMessage(
            id = 42L,
            type = GpuProcessPacketTypes.SURFACE_ALLOC,
            clientId = "tab-1",
            authToken = "secret-token",
            replyToId = 7L,
            error = null,
            payload = BinaryValue.ofObject(mapOf("width" to BinaryValue.ofInt(320))),
            binaryData = byteArrayOf(1, 2, 3, 4)
        )
        val encoded = msg.toBinaryValue()
        val decoded = GpuProcessIpcMessage.fromBinaryValue(encoded)
        expect(decoded).toEqual(msg)
        expect(decoded!!.hashCode()).toEqual(msg.hashCode())
        expect(GpuProcessIpcMessage.fromBinaryValue(BinaryValue.Null)).toBeNull()

        val caps = GpuProcessCapabilities(
            executionMode = GpuExecutionMode.HARDWARE,
            backendKind = GpuProcessBackendKind.VULKAN,
            adapterName = "TestGPU",
            gpuDeviceType = GpuDeviceType.DISCRETE_GPU,
            sharedHandleMode = GpuSharedHandleMode.SHM_RING,
            estimatedVramBytes = 4096L,
            computeSupported = true,
            maxWorkGroupSizeX = 256,
            maxStorageBufferRangeBytes = 1024L * 1024L
        )
        expect(GpuProcessCapabilities.fromBinaryValue(caps.toBinaryValue())).toEqual(caps)

        val telem = GpuProcessTelemetrySnapshot(
            executionMode = GpuExecutionMode.SOFTWARE,
            backendKind = GpuProcessBackendKind.ANGLE_GLES,
            adapterName = "ANGLE",
            gpuDeviceType = GpuDeviceType.INTEGRATED_GPU,
            sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
            estimatedVramBytes = 1024L,
            fps = 60.0,
            epochId = 3L,
            crashCount = 1,
            restartCount = 1,
            activeClientCount = 2,
            activeSurfaceCount = 3,
            totalFramesPresented = 120L,
            degradedToCpuFallback = false,
            workerPid = 999L
        )
        expect(GpuProcessTelemetrySnapshot.fromBinaryValue(telem.toBinaryValue())).toEqual(telem)

        val desc = GpuSharedSurfaceDescriptor(
            surfaceId = 5L,
            clientId = "c1",
            shmName = "ring-5",
            sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
            osHandleToken = "tok",
            width = 10,
            height = 10,
            strideBytes = 40,
            slotCount = 3,
            epochId = 2L
        )
        expect(GpuSharedSurfaceDescriptor.fromBinaryValue(desc.toBinaryValue())).toEqual(desc)
        expect(GpuSharedSurfaceDescriptor.fromBinaryValue(BinaryValue.Null)).toBeNull()
    }

    it("GpuCommandEncoder handles dynamic growth, reset, long payloads, and rejects corrupt binary batches", timeoutMs = 15_000L) {
        val enc = GpuCommandEncoder(initialCapacity = 64)
        for (i in 0 until 30) {
            enc.createBuffer(i.toLong() + 1L, 64, usageMask = 1 shl i.mod(4))
        }
        expect(enc.commandCount).toEqual(30)
        val batch = enc.toByteArray()
        expect(GpuCommandEncoder.decodeBatch(batch).size).toEqual(30)

        enc.reset()
        expect(enc.commandCount).toEqual(0)
        expect(GpuCommandEncoder.decodeBatch(enc.toByteArray()).size).toEqual(0)

        // Error branches: too short, bad magic, bad version, corrupt size, truncated record, bad opcode
        val errorInputs = listOf(
            ByteArray(4),
            ByteArray(16) { 0 }, // bad magic
            batch.copyOf().apply { GpuCommandEncoder.writeIntLE(this, 4, 99) }, // bad version
            batch.copyOf().apply { GpuCommandEncoder.writeIntLE(this, 12, batch.size + 100) }, // declared > size
            batch.copyOf(16).apply { GpuCommandEncoder.writeIntLE(this, 8, 1); GpuCommandEncoder.writeIntLE(this, 12, 16) }, // truncated record
            GpuCommandEncoder().createBuffer(1L, 16).toByteArray().apply { this[16] = 0x7F.toByte() } // unknown opcode
        )
        for (bad in errorInputs) {
            var threw = false
            try {
                GpuCommandEncoder.decodeBatch(bad)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            expect(threw).toBe(true)
        }
    }

    it("GpuSharedSurfaceRing enforces closed-ring errors, triple buffering, and validates corrupt headers on open", timeoutMs = 15_000L) {
        val ring = GpuSharedSurfaceRing.createInMemory("triple-ring", width = 4, height = 2, slotCount = 3, epochId = 9L)
        val manyDirty = List(20) { i -> GpuDirtyRect(i % 4, 0, 1, 1) } // exceeds MAX_DIRTY_RECTS=16 -> clamped
        val seq1 = ring.writeBackSlotAndPresent(ByteArray(4 * 2 * 4) { 11 }, manyDirty)
        expect(seq1).toEqual(1L)
        val snap1 = ring.readFrontFrame()!!
        expect(snap1.dirtyRects.size).toEqual(GpuSharedSurfaceRing.MAX_DIRTY_RECTS)
        expect(snap1.pixels[0]).toEqual(11.toByte())

        val seq2 = ring.writeBackSlotAndPresent(ByteArray(4 * 2 * 4) { 22 })
        val seq3 = ring.writeBackSlotAndPresent(ByteArray(4 * 2 * 4) { 33 })
        expect(seq2).toEqual(2L)
        expect(seq3).toEqual(3L)
        val snap = ring.readFrontFrame()!!
        expect(snap.dirtyRects.size).toEqual(0)
        expect(snap.pixels[0]).toEqual(33.toByte())

        ring.close()
        expect(ring.isClosed).toBe(true)
        expect(ring.readFrontFrame()).toBeNull()
        var closedErr = false
        try {
            ring.readHeader()
        } catch (_: IllegalStateException) {
            closedErr = true
        }
        expect(closedErr).toBe(true)

        // Corrupt backing magic returns null on open
        val badBacking = InMemoryGpuSharedMemoryBacking.createOrReplace("bad-magic", 1024)
        badBacking.writeInt32Volatile(0, 0x12345678)
        val badDesc = GpuSharedSurfaceDescriptor(1L, "c", "bad-magic", GpuSharedHandleMode.IN_MEMORY, width = 4, height = 2, strideBytes = 16)
        expect(GpuSharedSurfaceRing.open(badDesc)).toBeNull()
        badBacking.close(unlinkOnClose = true)
    }

    it("GpuServiceEngine covers auth, surface lifecycle, command ops, compute RPC, FPS window, and shutdown", timeoutMs = 15_000L) {
        var fakeClockMs = 1_000L
        val events = mutableListOf<GpuProcessIpcMessage>()
        val engine = GpuServiceEngine(
            expectedAuthToken = "tok-123",
            epochId = 5L,
            backendKind = GpuProcessBackendKind.VULKAN,
            forceSoftwareCompute = true,
            useInMemorySurfaces = true,
            workerPid = 1234L,
            onEvent = { _, ev -> events.add(ev) },
            nowMsProvider = { fakeClockMs }
        )

        // Unauthenticated non-hello fails
        val unauth = engine.handleMessage(GpuProcessIpcMessage(1L, GpuProcessPacketTypes.CONTEXT_CREATE, clientId = "c1"))
        expect(unauth.type).toEqual(GpuProcessPacketTypes.RES_ERROR)

        // Wrong token fails, valid token in payload succeeds
        val badHello = engine.handleMessage(GpuProcessIpcMessage(2L, GpuProcessPacketTypes.HELLO, clientId = "c1", authToken = "wrong"))
        expect(badHello.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
        val okHello = engine.handleMessage(
            GpuProcessIpcMessage(
                3L,
                GpuProcessPacketTypes.HELLO,
                clientId = "c1",
                payload = BinaryValue.ofObject(mapOf("authToken" to BinaryValue.ofString("tok-123")))
            )
        )
        expect(okHello.type).toEqual(GpuProcessPacketTypes.RES_OK)

        // Idempotent context create
        val c1 = engine.handleMessage(GpuProcessIpcMessage(4L, GpuProcessPacketTypes.CONTEXT_CREATE, clientId = "c1"))
        val c2 = engine.handleMessage(GpuProcessIpcMessage(5L, GpuProcessPacketTypes.CONTEXT_CREATE, clientId = "c1"))
        expect(c1.payload["contextId"]).toEqual(c2.payload["contextId"])
        expect(engine.hasNamespace("c1")).toBe(true)
        expect(engine.activeClientIds()).toEqual(setOf("c1"))

        // Unsupported op returns error
        val badOp = engine.handleMessage(GpuProcessIpcMessage(6L, "gpu.unknown.op", clientId = "c1"))
        expect(badOp.type).toEqual(GpuProcessPacketTypes.RES_ERROR)

        // Surface alloc, present via payload pixels, FPS tick >= 250ms, resize, and error on unknown surface
        val allocRes = engine.handleMessage(
            GpuProcessIpcMessage(
                7L,
                GpuProcessPacketTypes.SURFACE_ALLOC,
                clientId = "c1",
                payload = BinaryValue.ofObject(mapOf("width" to BinaryValue.ofInt(4), "height" to BinaryValue.ofInt(4), "slotCount" to BinaryValue.ofInt(3)))
            )
        )
        val surfDesc = GpuSharedSurfaceDescriptor.fromBinaryValue(allocRes.payload)!!
        fakeClockMs += 500L
        val presentRes = engine.handleMessage(
            GpuProcessIpcMessage(
                8L,
                GpuProcessPacketTypes.SURFACE_PRESENT,
                clientId = "c1",
                payload = BinaryValue.ofObject(
                    mapOf(
                        "surfaceId" to BinaryValue.ofInt64(surfDesc.surfaceId),
                        "pixels" to BinaryValue.ofBytes(ByteArray(4 * 4 * 4) { 9 }),
                        "dirtyRects" to BinaryValue.ofArray(listOf(BinaryValue.ofObject(mapOf("x" to BinaryValue.ofInt(0), "y" to BinaryValue.ofInt(0), "width" to BinaryValue.ofInt(2), "height" to BinaryValue.ofInt(2)))))
                    )
                )
            )
        )
        expect(presentRes.type).toEqual(GpuProcessPacketTypes.RES_OK)
        expect(events.any { it.type == GpuProcessPacketTypes.EVT_FRAME_PRESENTED }).toBe(true)

        val resizeBad = engine.handleMessage(
            GpuProcessIpcMessage(9L, GpuProcessPacketTypes.SURFACE_RESIZE, clientId = "c1", payload = BinaryValue.ofObject(mapOf("surfaceId" to BinaryValue.ofInt64(999L))))
        )
        expect(resizeBad.type).toEqual(GpuProcessPacketTypes.RES_ERROR)

        // Command batch covering texture ops, uploadTexturePlane, presentSurfaceBytes, computeBind, computeDispatch RPC, barrier, destroy
        val push = ByteArray(8).apply {
            GpuCommandEncoder.writeIntLE(this, 0, 2.0f.toRawBits())
            GpuCommandEncoder.writeIntLE(this, 4, 4)
        }
        val batch = GpuCommandEncoder()
            .createBuffer(1L, 16, usageMask = 0)
            .createBuffer(2L, 16, usageMask = 0x1F)
            .createBuffer(3L, 16, usageMask = 0)
            .updateBuffer(1L, 0, ByteArray(16).apply { repeat(4) { i -> GpuCommandEncoder.writeIntLE(this, i * 4, (i + 1).toFloat().toRawBits()) } })
            .updateBuffer(2L, 0, ByteArray(16).apply { repeat(4) { i -> GpuCommandEncoder.writeIntLE(this, i * 4, 1.0f.toRawBits()) } })
            .createTexture(10L, 4, 4)
            .uploadTexture(10L, 4, 4, ByteArray(4 * 4 * 4))
            .uploadTexturePlane(10L, planeIndex = 0, width = 4, height = 4, strideBytes = 4, planeBytes = ByteArray(16))
            .uploadTexturePlane(10L, planeIndex = 1, width = 2, height = 2, strideBytes = 4, planeBytes = byteArrayOf(1, 2, 9, 9, 3, 4, 9, 9))
            .presentSurfaceBytes(surfDesc.surfaceId, ByteArray(4 * 4 * 4) { 42 }, 4, 4, strideBytes = 16)
            .createShaderSpirv(20L, makeTestAxpySpirv(), "axpy")
            .createComputePipeline(30L, 20L, 3, 8, "main")
            .computeBind(30L, mapOf(0 to 1L, 1 to 2L, 2 to 3L))
            .computePushConstants(0, push)
            .memoryBarrier(0)
            .computeDispatch(1, 1, 1)
            .destroyTexture(10L)
        val batchRes = engine.handleMessage(GpuProcessIpcMessage(10L, GpuProcessPacketTypes.COMMAND_BATCH, clientId = "c1", binaryData = batch.toByteArray()))
        expect(batchRes.payload["executedCommands"]?.asInt(0)).toEqual(17)

        // RPC compute dispatch + telemetry + supervision stats
        val rpcDispatch = engine.handleMessage(
            GpuProcessIpcMessage(
                11L,
                GpuProcessPacketTypes.COMPUTE_DISPATCH,
                clientId = "c1",
                payload = BinaryValue.ofObject(mapOf("pipelineId" to BinaryValue.ofInt64(30L), "groupX" to BinaryValue.ofInt(1))),
                binaryData = push
            )
        )
        expect(rpcDispatch.type).toEqual(GpuProcessPacketTypes.RES_OK)

        engine.updateSupervisionStats(crashCount = 2, restartCount = 1, degradedToCpuFallback = true)
        val telemRes = engine.handleMessage(GpuProcessIpcMessage(12L, GpuProcessPacketTypes.TELEMETRY_GET, clientId = "c1"))
        val snap = GpuProcessTelemetrySnapshot.fromBinaryValue(telemRes.payload)
        expect(snap.crashCount).toEqual(2)
        expect(snap.degradedToCpuFallback).toBe(true)
        expect(snap.fps > 0.0).toBe(true)

        // Shutdown via IPC and reject subsequent messages
        val shutRes = engine.handleMessage(GpuProcessIpcMessage(13L, GpuProcessPacketTypes.SHUTDOWN, clientId = "c1"))
        expect(shutRes.type).toEqual(GpuProcessPacketTypes.RES_OK)
        expect(engine.isShutdown).toBe(true)
        val afterShut = engine.handleMessage(GpuProcessIpcMessage(14L, GpuProcessPacketTypes.PING, clientId = "c1"))
        expect(afterShut.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
    }

    it("InMemoryGpuProcessTransport, GpuProcessHostBridge, and GpuProcessManager cover client events, watchdog, and escalation paths", timeoutMs = 15_000L) {
        // Transport disconnected/empty cases
        val transport = InMemoryGpuProcessTransport()
        expect(transport.isSupported).toBe(true)
        expect(transport.isServerRunning).toBe(false)
        expect(transport.openClientSession("ep", "", "c1", 100)).toBeNull()
        expect(transport.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(false)
        expect(transport.sendEventToClient("c1", GpuProcessIpcMessage(type = "evt"))).toBe(false)

        val unattachedClient = GpuProcessClient("offline")
        expect(unattachedClient.connect(transport, "ep", "tok")).toBe(false)
        expect(unattachedClient.lastError).toBeNotNull()

        // Manager with allowAngleFallback = false escalates VULKAN -> SWIFTSHADER -> CPU_FALLBACK
        var fakeMs = 5_000L
        val manager = GpuProcessManager(
            initialConfig = GpuProcessConfig(
                preferHardwareVulkan = true,
                allowAngleFallback = false,
                allowSoftwareFallback = true,
                maxCrashRestarts = 2,
                crashWindowMs = 1_000L
            ),
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true,
            nowMsProvider = { fakeMs }
        )
        try {
            val bridge = GpuProcessHostBridge(manager)
            val client = bridge.attachClient("tab-bridge")
            var presentedCount = 0
            client.onFramePresented = { presentedCount++ }

            expect(manager.pingWatchdog()).toBe(true)
            val surf = client.allocSurface(4, 4)
            expect(bridge.submitSurfaceFrame(client, surf.surfaceId, ByteArray(4 * 4 * 4) { 77 }, 4, 4, strideBytes = 16)).toEqual(1)
            val frame = bridge.readPresentedFrame(surf)
            expect(frame).toBeNotNull()
            expect(frame!!.pixels[0]).toEqual(77.toByte())
            expect(bridge.importPresentedSurface(surf)?.also { it.close() }).toBeNotNull()

            // Trigger frame presented event via presentSurface
            client.presentSurface(surf.surfaceId, ByteArray(4 * 4 * 4) { 88 })
            expect(presentedCount).toEqual(1)
            expect(client.fetchTelemetry().totalFramesPresented >= 2L).toBe(true)

            // Crash 1 -> SWIFTSHADER (skipping ANGLE because allowAngleFallback=false)
            fakeMs += 200L
            val ev1 = manager.simulateCrash("GPU hang #1")
            expect(ev1.backendKind).toEqual(GpuProcessBackendKind.SWIFTSHADER)

            // Advance past crashWindowMs so window prunes old crash, then crash again -> CPU_FALLBACK
            fakeMs += 5_000L
            val ev2 = manager.simulateCrash("GPU hang #2")
            expect(ev2.backendKind).toEqual(GpuProcessBackendKind.CPU_FALLBACK)
            expect(ev2.degradedToCpuFallback).toBe(true)

            bridge.detachClient("tab-bridge")
        } finally {
            manager.resetForTests()
            expect(manager.epochId).toEqual(1L)
            expect(manager.crashCount).toEqual(0)
        }
    }
}
