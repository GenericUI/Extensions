package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext
import com.nexustools.genericui.ext.gpuprocess.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.gpuprocess.res.R
import com.nexustools.genericui.ext.gpuprocess.res.RC
import com.nexustools.genericui.ext.gpuprocess.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference

private class Wave11ThrowingCloseVkContext(
    private val delegate: SoftwareVulkanComputeContext = SoftwareVulkanComputeContext()
) : VKContext by delegate, AutoCloseable {
    override fun close() {
        throw RuntimeException("close boom")
    }
}

private class Wave11CustomClientChannel(
    override val clientId: String,
    override var isConnected: Boolean = true,
    private val onSend: suspend (GpuProcessIpcMessage, Long) -> GpuProcessIpcMessage
) : GpuProcessClientChannel {
    private var eventListener: ((GpuProcessIpcMessage) -> Unit)? = null

    override suspend fun sendRequest(request: GpuProcessIpcMessage, timeoutMs: Long): GpuProcessIpcMessage =
        onSend(request, timeoutMs)

    override fun onEvent(listener: (GpuProcessIpcMessage) -> Unit): () -> Unit {
        eventListener = listener
        return { eventListener = null }
    }

    fun emit(event: GpuProcessIpcMessage) {
        eventListener?.invoke(event)
    }

    override fun close() {
        isConnected = false
    }
}

@JestSuite
val wave11GpuProcessSuite: JestSuiteNode = jestSuite("Wave11GpuProcessTest") {

    afterEach {
        GenericUiExtensionRegistry.unregisterLifecycleHook(GpuProcessExtension)
        GpuProcessExtension.resetForTests()
    }

    it("covers generated R, RC, Resource, GeneratedResourceRegistry, and data model edge branches", timeoutMs = 15_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        GeneratedResourceRegistry.ensureInitialized()
        expect(R).toBe(Resource)

        expect(RC.drawable).toBe(Resource.drawable)
        expect(RC.string).toBe(Resource.string)
        expect(RC.color).toBe(Resource.color)
        expect(RC.dimen).toBe(Resource.dimen)
        expect(RC.integer).toBe(Resource.integer)
        expect(RC.bool).toBe(Resource.bool)
        expect(RC.raw).toBe(Resource.raw)
        expect(RC.font).toBe(Resource.font)
        expect(RC.xml).toBe(Resource.xml)
        expect(RC.style).toBe(Resource.style)

        val rawId = ResourceID(
            id = 0x6c0d0099,
            type = ResourceType.RAW,
            name = "gpu_wave11_raw",
            relativePath = "gui/ext/graphics/gpuprocess/raw/gpu_wave11_raw.bin",
            nativeLibraryGroupId = "genericui-ext-gpuprocess"
        )
        expect(RC.getString(rawId)).toEqual("gpu_wave11_raw")
        expect(RC.getString(rawId, "arg1")).toEqual("gpu_wave11_raw")
        expect(RC.getColor(rawId)).toEqual(RgbaColor.BLACK)
        expect(RC.getDimen(rawId)).toBe(0f)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(RC.icon(rawId).startsWith("res://")).toBe(true)

        expect(Resource.getString(rawId, "fmt")).toEqual("gpu_wave11_raw")
        expect(Resource.getColor(rawId)).toEqual(RgbaColor.BLACK)
        expect(Resource.getDimenPx(rawId)).toBe(0f)
        expect(Resource.getInteger(rawId)).toBe(0)
        expect(Resource.getBool(rawId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()

        // GpuContextLostEvent getters & BinaryValue.ofMap / missing-field branches
        val lost = GpuContextLostEvent(3L, "lost-reason", GpuProcessBackendKind.VULKAN, false, 4)
        expect(lost.reason).toEqual("lost-reason")
        expect(lost.restartCount).toBe(4)
        expect(GpuContextLostEvent.fromBinaryValue(BinaryValue.ofInt(1))).toBeNull()
        expect(GpuContextLostEvent.fromBinaryValue(BinaryValue.ofMap(emptyMap()))).toBeNull()
        val lostDefaults = GpuContextLostEvent.fromBinaryValue(
            BinaryValue.ofMap(mapOf("epochId" to BinaryValue.ofInt64(5L)))
        )
        expect(lostDefaults!!.reason).toEqual("GPU context lost")
        expect(lostDefaults.backendKind).toBe(GpuProcessBackendKind.CPU_FALLBACK)
        expect(lostDefaults.degradedToCpuFallback).toBe(false)
        expect(lostDefaults.restartCount).toBe(0)

        // GpuFramePresentedEvent getters & BinaryValue edge branches
        val presented = GpuFramePresentedEvent(10L, 20L, 30L, 64, 48)
        expect(presented.surfaceId).toBe(10L)
        expect(presented.epochId).toBe(30L)
        expect(presented.width).toBe(64)
        expect(presented.height).toBe(48)
        expect(GpuFramePresentedEvent.fromBinaryValue(null)).toBeNull()
        expect(GpuFramePresentedEvent.fromBinaryValue(BinaryValue.ofInt(1))).toBeNull()
        expect(GpuFramePresentedEvent.fromBinaryValue(BinaryValue.ofMap(emptyMap()))).toBeNull()
        expect(GpuFramePresentedEvent.fromBinaryValue(BinaryValue.ofMap(mapOf("surfaceId" to BinaryValue.ofInt64(-2L))))).toBeNull()
        val presDefaults = GpuFramePresentedEvent.fromBinaryValue(
            BinaryValue.ofMap(mapOf("surfaceId" to BinaryValue.ofInt64(7L)))
        )
        expect(presDefaults!!.frameSeq).toBe(0L)
        expect(presDefaults.epochId).toBe(0L)
        expect(presDefaults.width).toBe(0)
        expect(presDefaults.height).toBe(0)

        // GpuSharedSurfaceDescriptor getters & BinaryValue edge branches
        val desc = GpuSharedSurfaceDescriptor(1L, "c", "shm", GpuSharedHandleMode.IN_MEMORY, "tok", 8, 4, 32, 1, 2, 9L)
        expect(desc.osHandleToken).toEqual("tok")
        expect(desc.strideBytes).toBe(32)
        expect(desc.epochId).toBe(9L)
        expect(GpuSharedSurfaceDescriptor.fromBinaryValue(null)).toBeNull()
        expect(GpuSharedSurfaceDescriptor.fromBinaryValue(BinaryValue.ofInt(1))).toBeNull()
        expect(GpuSharedSurfaceDescriptor.fromBinaryValue(BinaryValue.ofMap(emptyMap()))).toBeNull()
        expect(
            GpuSharedSurfaceDescriptor.fromBinaryValue(
                BinaryValue.ofMap(mapOf("surfaceId" to BinaryValue.ofInt64(1L), "shmName" to BinaryValue.ofString("")))
            )
        ).toBeNull()
        val descDefaults = GpuSharedSurfaceDescriptor.fromBinaryValue(
            BinaryValue.ofMap(mapOf("surfaceId" to BinaryValue.ofInt64(2L), "shmName" to BinaryValue.ofString("s2")))
        )
        expect(descDefaults!!.clientId).toEqual("")
        expect(descDefaults.width).toBe(1)
        expect(descDefaults.height).toBe(1)
        expect(descDefaults.strideBytes).toBe(4)

        // GpuProcessCapabilities & GpuProcessTelemetrySnapshot getters & empty-map fallbacks
        val caps = GpuProcessCapabilities(
            executionMode = GpuExecutionMode.SOFTWARE,
            backendKind = GpuProcessBackendKind.SWIFTSHADER,
            adapterName = "Sw",
            gpuDeviceType = GpuDeviceType.CPU,
            sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
            estimatedVramBytes = 100L,
            computeSupported = true,
            maxWorkGroupSizeX = 256,
            maxStorageBufferRangeBytes = 4096L
        )
        expect(caps.computeSupported).toBe(true)
        expect(caps.maxWorkGroupSizeX).toBe(256)
        expect(caps.maxStorageBufferRangeBytes).toBe(4096L)
        expect(GpuProcessCapabilities.fromBinaryValue(BinaryValue.ofInt(1))).toEqual(GpuProcessCapabilities())
        expect(GpuProcessCapabilities.fromBinaryValue(BinaryValue.ofMap(emptyMap()))).toEqual(GpuProcessCapabilities())

        val snap = GpuProcessTelemetrySnapshot(gpuDeviceType = GpuDeviceType.CPU, sharedHandleMode = GpuSharedHandleMode.IN_MEMORY)
        expect(snap.gpuDeviceType).toBe(GpuDeviceType.CPU)
        expect(snap.sharedHandleMode).toBe(GpuSharedHandleMode.IN_MEMORY)
        expect(GpuProcessTelemetrySnapshot.fromBinaryValue(BinaryValue.ofInt(1))).toEqual(GpuProcessTelemetrySnapshot())
        expect(GpuProcessTelemetrySnapshot.fromBinaryValue(BinaryValue.ofMap(emptyMap()))).toEqual(GpuProcessTelemetrySnapshot())

        // GpuProcessConfig & GpuFrontFrameSnapshot & GpuDecodedCommand & GpuSurfaceRingHeader getters
        val cfg = GpuProcessConfig()
        expect(cfg.swingSubprocessMode).toBe(true)
        expect(cfg.watchdogTimeoutMs).toBe(5_000L)
        expect(cfg.enableGpuTelemetry).toBe(true)
        expect(cfg.desktopBinaryBaseName).toEqual("")
        expect(cfg.swingMainClass).toEqual("")

        val ff = GpuFrontFrameSnapshot(1L, 4, 3, 16, 1, 2L, emptyList(), ByteArray(0))
        expect(ff.width).toBe(4)
        expect(ff.height).toBe(3)
        expect(ff.strideBytes).toBe(16)
        expect(ff.pixelFormat).toBe(1)

        val dcmd = GpuDecodedCommand(GpuCommandOp.MEMORY_BARRIER, 1, 2L, 3L, 4, 5, 6, 7, "lbl", byteArrayOf(9))
        expect(dcmd.flags).toBe(1)
        expect(dcmd.resourceId).toBe(2L)
        expect(dcmd.secondaryId).toBe(3L)
        expect(dcmd.arg0).toBe(4)
        expect(dcmd.arg1).toBe(5)
        expect(dcmd.arg2).toBe(6)
        expect(dcmd.arg3).toBe(7)
        expect(dcmd.label).toEqual("lbl")
        expect(dcmd.payload.size).toBe(1)

        val hdr = GpuSurfaceRingHeader(1, 1, 4, 4, 16, 2, 2, 0, 1L, 3, 1L)
        expect(hdr.pixelFormat).toBe(2)
        expect(hdr.dirtyRectCount).toBe(3)

        // GpuProcessIpcMessage equals/hashCode/fromBinaryValue edge branches
        val msgBase = GpuProcessIpcMessage(
            id = 1L,
            type = "t",
            clientId = "c",
            authToken = "a",
            replyToId = 2L,
            error = "e",
            payload = BinaryValue.ofInt(7),
            binaryData = byteArrayOf(1, 2)
        )
        expect(msgBase.replyToId).toBe(2L)
        expect(msgBase.equals(msgBase)).toBe(true)
        expect(msgBase == msgBase.copy(type = "x")).toBe(false)
        expect(msgBase == msgBase.copy(clientId = "x")).toBe(false)
        expect(msgBase == msgBase.copy(authToken = "x")).toBe(false)
        expect(msgBase == msgBase.copy(replyToId = 99L)).toBe(false)
        expect(msgBase == msgBase.copy(error = "x")).toBe(false)
        expect(msgBase == msgBase.copy(payload = BinaryValue.ofInt(8))).toBe(false)
        expect(msgBase == msgBase.copy(binaryData = byteArrayOf(3))).toBe(false)
        val msgNullOpt = GpuProcessIpcMessage(type = "t")
        expect(msgNullOpt.hashCode() != 0).toBe(true)
        expect(GpuProcessIpcMessage.fromBinaryValue(null)).toBeNull()
        expect(GpuProcessIpcMessage.fromBinaryValue(BinaryValue.ofInt(1))).toBeNull()
        expect(GpuProcessIpcMessage.fromBinaryValue(BinaryValue.ofMap(emptyMap()))).toBeNull()
        val parsedMin = GpuProcessIpcMessage.fromBinaryValue(
            BinaryValue.ofMap(
                mapOf(
                    "type" to BinaryValue.ofString("ping"),
                    "replyToId" to BinaryValue.Null,
                    "error" to BinaryValue.Null
                )
            )
        )
        expect(parsedMin!!.id).toBe(0L)
        expect(parsedMin.clientId).toEqual("")
        expect(parsedMin.replyToId).toBeNull()
        expect(parsedMin.error).toBeNull()
        expect(parsedMin.payload).toEqual(BinaryValue.Null)

        // GpuProcessExtension default install & idempotent re-install
        GpuProcessExtension.install()
        GpuProcessExtension.install()
        expect(GpuProcessExtension.config).toEqual(GpuProcessConfig())
        GpuProcessExtension.shutdown()
    }

    it("covers InMemoryGpuSharedMemoryBacking, GpuSharedSurfaceRing, GpuPlatformSurfaceBridge, and PlatformGpuProcessSupport", timeoutMs = 15_000L) {
        // PlatformGpuProcessSupport closeComputeContext exception swallow
        PlatformGpuProcessSupport.closeComputeContext(Wave11ThrowingCloseVkContext())

        // InMemoryGpuSharedMemoryBacking edge branches
        val memName = "w11-mem-${System.nanoTime()}"
        val mem = InMemoryGpuSharedMemoryBacking.createOrReplace(memName, 128)
        try {
            mem.readBytes(0, ByteArray(4), 0, 0)
            mem.writeBytes(0, ByteArray(4), 0, -1)
            mem.close(unlinkOnClose = false)
            expect(InMemoryGpuSharedMemoryBacking.openExisting(memName)).toBeNull()

            var closedErrCount = 0
            try { mem.readInt32Volatile(0) } catch (_: IllegalStateException) { closedErrCount++ }
            try { mem.writeInt32Volatile(0, 1) } catch (_: IllegalStateException) { closedErrCount++ }
            try { mem.readInt64Volatile(0) } catch (_: IllegalStateException) { closedErrCount++ }
            try { mem.writeInt64Volatile(0, 1L) } catch (_: IllegalStateException) { closedErrCount++ }
            try { mem.readBytes(0, ByteArray(4), 0, 4) } catch (_: IllegalStateException) { closedErrCount++ }
            try { mem.writeBytes(0, ByteArray(4), 0, 4) } catch (_: IllegalStateException) { closedErrCount++ }
            expect(closedErrCount).toBe(6)
        } finally {
            InMemoryGpuSharedMemoryBacking.unregister(memName)
        }

        // GpuSharedSurfaceRing getters, empty write/null epochId, closed checks, and validateAndWrap invalid headers
        val ring = GpuSharedSurfaceRing.createInMemory("w11-ring-${System.nanoTime()}", 4, 2, slotCount = 2)
        expect(ring.width).toBe(4)
        expect(ring.height).toBe(2)
        expect(ring.strideBytes).toBe(16)
        expect(ring.pixelFormat).toBe(GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888)
        expect(ring.slotCount).toBe(2)
        expect(ring.slotByteSize).toBe(32)
        expect(ring.writeBackSlotAndPresent(ByteArray(0), epochId = null)).toBe(1L)
        ring.close()
        var ringErrs = 0
        try { ring.acquireBackSlotIndex() } catch (_: IllegalStateException) { ringErrs++ }
        try { ring.writeBackSlotAndPresent(ByteArray(4)) } catch (_: IllegalStateException) { ringErrs++ }
        expect(ringErrs).toBe(2)

        val badRingName = "w11-bad-ring-${System.nanoTime()}"
        val badBacking = InMemoryGpuSharedMemoryBacking.createOrReplace(badRingName, 512)
        try {
            val badDesc = GpuSharedSurfaceDescriptor(1L, "c", badRingName, GpuSharedHandleMode.IN_MEMORY, width = 2, height = 2, strideBytes = 8)
            // Bad version
            badBacking.writeInt32Volatile(0, GpuSharedSurfaceRing.MAGIC)
            badBacking.writeInt32Volatile(4, 99)
            expect(GpuSharedSurfaceRing.open(badDesc)).toBeNull()

            // Valid magic/version, invalid width/height/stride/slotCount
            badBacking.writeInt32Volatile(4, GpuSharedSurfaceRing.VERSION)
            badBacking.writeInt32Volatile(8, 0)
            expect(GpuSharedSurfaceRing.open(badDesc)).toBeNull()
            badBacking.writeInt32Volatile(8, 2)
            badBacking.writeInt32Volatile(12, 0)
            expect(GpuSharedSurfaceRing.open(badDesc)).toBeNull()
            badBacking.writeInt32Volatile(12, 2)
            badBacking.writeInt32Volatile(16, 4)
            expect(GpuSharedSurfaceRing.open(badDesc)).toBeNull()
            badBacking.writeInt32Volatile(16, 8)
            badBacking.writeInt32Volatile(24, 1)
            expect(GpuSharedSurfaceRing.open(badDesc)).toBeNull()
            badBacking.writeInt32Volatile(24, 4)
            expect(GpuSharedSurfaceRing.open(badDesc)).toBeNull()
        } finally {
            badBacking.close(unlinkOnClose = true)
        }

        // GpuSharedSurfaceRing.create default inMemoryOnly=false (uses JVM MappedByteBuffer)
        val shmRing = GpuSharedSurfaceRing.create("w11-jvm-ring-${System.nanoTime()}", 2, 2)
        expect(shmRing.sharedHandleMode).toBe(GpuSharedHandleMode.SHM_RING)
        shmRing.close()

        // GpuPlatformSurfaceBridge.jvm edge branches: blank name, getters, zero-length RW, closed checks, double close
        val blankBacking = GpuPlatformSurfaceBridge.createSharedMemoryBacking("   ", 64)
        try {
            expect(blankBacking.name).toEqual("   ")
            expect(blankBacking.totalBytes).toBe(64)
            blankBacking.readBytes(0, ByteArray(4), 0, 0)
            blankBacking.writeBytes(0, ByteArray(4), 0, 0)
        } finally {
            blankBacking.close(unlinkOnClose = true)
            blankBacking.close(unlinkOnClose = true)
        }
        var jvmClosedErrs = 0
        try { blankBacking.readInt32Volatile(0) } catch (_: IllegalStateException) { jvmClosedErrs++ }
        try { blankBacking.writeInt32Volatile(0, 1) } catch (_: IllegalStateException) { jvmClosedErrs++ }
        try { blankBacking.readInt64Volatile(0) } catch (_: IllegalStateException) { jvmClosedErrs++ }
        try { blankBacking.writeInt64Volatile(0, 1L) } catch (_: IllegalStateException) { jvmClosedErrs++ }
        try { blankBacking.readBytes(0, ByteArray(4), 0, 4) } catch (_: IllegalStateException) { jvmClosedErrs++ }
        try { blankBacking.writeBytes(0, ByteArray(4), 0, 4) } catch (_: IllegalStateException) { jvmClosedErrs++ }
        expect(jvmClosedErrs).toBe(6)
    }

    it("covers GpuCommandEncoder, GpuContextNamespace, GpuServiceEngine, GpuProcessClient, GpuProcessHostBridge, and GpuProcessManager", timeoutMs = 15_000L) {
        // GpuCommandEncoder default stride overloads & corrupt bounds
        val enc = GpuCommandEncoder()
            .presentSurfaceBytes(1L, ByteArray(16), width = 2, height = 2)
            .uploadTexturePlane(2L, planeIndex = 0, width = 4, height = 2, planeBytes = ByteArray(8))
        expect(GpuCommandEncoder.decodeBatch(enc.toByteArray()).size).toBe(2)

        var encErrs = 0
        try { enc.presentSurfaceBytes(1L, ByteArray(4), width = 2, height = 0) } catch (_: IllegalArgumentException) { encErrs++ }
        try { enc.uploadTexturePlane(1L, 0, width = 2, height = 0, planeBytes = ByteArray(4)) } catch (_: IllegalArgumentException) { encErrs++ }
        val negCount = ByteArray(16)
        GpuCommandEncoder.writeIntLE(negCount, 0, GpuCommandEncoder.MAGIC)
        GpuCommandEncoder.writeIntLE(negCount, 4, GpuCommandEncoder.FORMAT_VERSION)
        GpuCommandEncoder.writeIntLE(negCount, 8, -1)
        GpuCommandEncoder.writeIntLE(negCount, 12, 16)
        try { GpuCommandEncoder.decodeBatch(negCount) } catch (_: IllegalArgumentException) { encErrs++ }
        val smallDeclared = negCount.copyOf()
        GpuCommandEncoder.writeIntLE(smallDeclared, 8, 0)
        GpuCommandEncoder.writeIntLE(smallDeclared, 12, 8)
        try { GpuCommandEncoder.decodeBatch(smallDeclared) } catch (_: IllegalArgumentException) { encErrs++ }
        val negPayload = ByteArray(16 + 42)
        GpuCommandEncoder.writeIntLE(negPayload, 0, GpuCommandEncoder.MAGIC)
        GpuCommandEncoder.writeIntLE(negPayload, 4, GpuCommandEncoder.FORMAT_VERSION)
        GpuCommandEncoder.writeIntLE(negPayload, 8, 1)
        GpuCommandEncoder.writeIntLE(negPayload, 12, negPayload.size)
        negPayload[16] = GpuCommandOp.CREATE_BUFFER.opcode.toByte()
        GpuCommandEncoder.writeIntLE(negPayload, 16 + 38, -5)
        try { GpuCommandEncoder.decodeBatch(negPayload) } catch (_: IllegalArgumentException) { encErrs++ }
        expect(encErrs).toBe(5)

        // GpuContextNamespace normal destroyAll + SurfaceEntry getters
        val swCtx = SoftwareVulkanComputeContext()
        val ns = GpuContextNamespace("w11-ns", 1L)
        expect(ns.pipelineBindings.isEmpty()).toBe(true)
        ns.buffers[1L] = swCtx.createBuffer(VKBufferDescriptor(8L, setOf(VKBufferUsage.STORAGE)))
        ns.textures[2L] = swCtx.createTexture(VKTextureDescriptor(2, 2, VKTextureFormat.RGBA8_UNORM))
        ns.shaders[3L] = swCtx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "void main(){}"))
        ns.pipelines[4L] = swCtx.createComputePipeline(VKComputePipelineDescriptor(ns.shaders[3L]!!))
        ns.bindGroups[5L] = swCtx.createBindGroup(VKBindGroupDescriptor(emptyList()))
        val nsRing = GpuSharedSurfaceRing.createInMemory("w11-ns-ring-${System.nanoTime()}", 2, 2)
        val nsDesc = GpuSharedSurfaceDescriptor(6L, "w11-ns", nsRing.name, GpuSharedHandleMode.IN_MEMORY, width = 2, height = 2, strideBytes = 8)
        val surfEntry = GpuContextNamespace.SurfaceEntry(6L, nsDesc, nsRing)
        expect(surfEntry.surfaceId).toBe(6L)
        expect(surfEntry.descriptor.surfaceId).toBe(6L)
        expect(surfEntry.ring.isClosed).toBe(false)
        ns.surfaces[6L] = surfEntry
        ns.destroyAll(swCtx)
        expect(nsRing.isClosed).toBe(true)

        // GpuServiceEngine default constructor check
        val defaultEngine = GpuServiceEngine(expectedAuthToken = "")
        try {
            expect(defaultEngine.epochId).toBe(1L)
            expect(defaultEngine.backendKind).toBe(GpuProcessBackendKind.VULKAN)
            val defHello = defaultEngine.handleMessage(GpuProcessIpcMessage(id = 1L, type = GpuProcessPacketTypes.HELLO, clientId = ""))
            expect(defHello.type).toEqual(GpuProcessPacketTypes.RES_OK)
        } finally {
            defaultEngine.shutdown()
        }

        // GpuServiceEngine empty authToken, blank clientId, defaults, overwrites, and errors (software compute for dummy SPIR-V)
        val engine = GpuServiceEngine(expectedAuthToken = "", forceSoftwareCompute = true)
        try {
            expect(engine.epochId).toBe(1L)
            expect(engine.backendKind).toBe(GpuProcessBackendKind.VULKAN)

            val helloOk = engine.handleMessage(GpuProcessIpcMessage(id = 1L, type = GpuProcessPacketTypes.HELLO, clientId = ""))
            expect(helloOk.type).toEqual(GpuProcessPacketTypes.RES_OK)

            // CONTEXT_DESTROY when namespace does not exist yet
            expect(engine.handleMessage(GpuProcessIpcMessage(id = 2L, type = GpuProcessPacketTypes.CONTEXT_DESTROY, clientId = "default")).type)
                .toEqual(GpuProcessPacketTypes.RES_OK)

            // SURFACE_ALLOC with default payload fields, then overwrite same surfaceId
            val alloc1 = engine.handleMessage(
                GpuProcessIpcMessage(
                    id = 3L,
                    type = GpuProcessPacketTypes.SURFACE_ALLOC,
                    clientId = "default",
                    payload = BinaryValue.ofObject(mapOf("surfaceId" to BinaryValue.ofInt64(9L)))
                )
            )
            expect(alloc1.type).toEqual(GpuProcessPacketTypes.RES_OK)
            val alloc2 = engine.handleMessage(
                GpuProcessIpcMessage(
                    id = 4L,
                    type = GpuProcessPacketTypes.SURFACE_ALLOC,
                    clientId = "default",
                    payload = BinaryValue.ofObject(mapOf("surfaceId" to BinaryValue.ofInt64(9L)))
                )
            )
            expect(alloc2.type).toEqual(GpuProcessPacketTypes.RES_OK)

            // SURFACE_RESIZE with omitted width/height
            val resized = engine.handleMessage(
                GpuProcessIpcMessage(
                    id = 5L,
                    type = GpuProcessPacketTypes.SURFACE_RESIZE,
                    clientId = "default",
                    payload = BinaryValue.ofObject(mapOf("surfaceId" to BinaryValue.ofInt64(9L)))
                )
            )
            expect(resized.type).toEqual(GpuProcessPacketTypes.RES_OK)

            // SURFACE_PRESENT with payload["pixels"], non-array dirtyRects, and missing pixels fallback
            val pres1 = engine.handleMessage(
                GpuProcessIpcMessage(
                    id = 6L,
                    type = GpuProcessPacketTypes.SURFACE_PRESENT,
                    clientId = "default",
                    payload = BinaryValue.ofObject(
                        mapOf(
                            "surfaceId" to BinaryValue.ofInt64(9L),
                            "pixels" to BinaryValue.ofBytes(ByteArray(16)),
                            "dirtyRects" to BinaryValue.ofInt(1)
                        )
                    )
                )
            )
            expect(pres1.type).toEqual(GpuProcessPacketTypes.RES_OK)
            val pres2 = engine.handleMessage(
                GpuProcessIpcMessage(
                    id = 7L,
                    type = GpuProcessPacketTypes.SURFACE_PRESENT,
                    clientId = "default",
                    payload = BinaryValue.ofObject(
                        mapOf(
                            "surfaceId" to BinaryValue.ofInt64(9L),
                            "dirtyRects" to BinaryValue.ofArray(
                                listOf(BinaryValue.ofInt(9), BinaryValue.ofMap(emptyMap()))
                            )
                        )
                    )
                )
            )
            expect(pres2.type).toEqual(GpuProcessPacketTypes.RES_OK)

            // COMMAND_BATCH covering overwrites, missing destroys, blank entryPoint, strided single-channel plane, and empty present
            val batchEnc = GpuCommandEncoder()
                .createBuffer(1L, 16, usageMask = 1 shl 30)
                .createBuffer(1L, 16, usageMask = 1)
                .destroyBuffer(999L)
                .createTexture(2L, 4, 2, formatOrdinal = 999)
                .uploadTexturePlane(2L, planeIndex = 1, width = 4, height = 2, strideBytes = 6, planeBytes = ByteArray(12))
                .createTexture(2L, 4, 2, formatOrdinal = 0)
                .destroyTexture(2L)
                .destroyTexture(999L)
                .createShaderSpirv(3L, ByteArray(16))
                .createShaderSpirv(3L, ByteArray(16))
                .createComputePipeline(4L, 3L, entryPoint = "")
                .createComputePipeline(4L, 3L, entryPoint = "")
                .computeBind(4L, mapOf(0 to 1L))
                .presentSurfaceBytes(9L, ByteArray(0), width = 4, height = 4)
            expect(
                engine.handleMessage(
                    GpuProcessIpcMessage(
                        id = 8L,
                        type = GpuProcessPacketTypes.COMMAND_BATCH,
                        clientId = "default",
                        binaryData = batchEnc.toByteArray()
                    )
                ).type
            ).toEqual(GpuProcessPacketTypes.RES_OK)

            // COMPUTE_DISPATCH RPC with omitted pipelineId/groups & pushConstants binaryData
            expect(
                engine.handleMessage(
                    GpuProcessIpcMessage(
                        id = 9L,
                        type = GpuProcessPacketTypes.COMPUTE_DISPATCH,
                        clientId = "default",
                        payload = BinaryValue.ofObject(emptyMap()),
                        binaryData = byteArrayOf(1, 2, 3, 4)
                    )
                ).type
            ).toEqual(GpuProcessPacketTypes.RES_OK)

            // BUFFER_READBACK RPC with omitted offsetBytes and byteLength
            expect(
                engine.handleMessage(
                    GpuProcessIpcMessage(
                        id = 10L,
                        type = GpuProcessPacketTypes.BUFFER_READBACK,
                        clientId = "default",
                        payload = BinaryValue.ofObject(mapOf("bufferId" to BinaryValue.ofInt64(1L)))
                    )
                ).type
            ).toEqual(GpuProcessPacketTypes.RES_OK)

            // TELEMETRY_GET & unsupported op
            expect(engine.handleMessage(GpuProcessIpcMessage(id = 11L, type = GpuProcessPacketTypes.TELEMETRY_GET, clientId = "default")).type)
                .toEqual(GpuProcessPacketTypes.RES_OK)
            expect(engine.handleMessage(GpuProcessIpcMessage(id = 12L, type = "unknown.op", clientId = "default")).type)
                .toEqual(GpuProcessPacketTypes.RES_ERROR)

            // Invalid UPLOAD_TEXTURE_PLANE args & unbound COMPUTE_DISPATCH in batch
            val badPlane1 = GpuCommandEncoder().createTexture(20L, 2, 2).appendCommand(
                op = GpuCommandOp.UPLOAD_TEXTURE_PLANE,
                resourceId = 20L,
                arg0 = -1,
                arg1 = 2,
                arg2 = 2,
                arg3 = 2
            )
            expect(engine.handleMessage(GpuProcessIpcMessage(id = 13L, type = GpuProcessPacketTypes.COMMAND_BATCH, clientId = "default", binaryData = badPlane1.toByteArray())).type)
                .toEqual(GpuProcessPacketTypes.RES_ERROR)
            val badPlane2 = GpuCommandEncoder().appendCommand(GpuCommandOp.UPLOAD_TEXTURE_PLANE, resourceId = 20L, arg0 = 0, arg1 = 0, arg2 = 2, arg3 = 2)
            expect(engine.handleMessage(GpuProcessIpcMessage(id = 14L, type = GpuProcessPacketTypes.COMMAND_BATCH, clientId = "default", binaryData = badPlane2.toByteArray())).type)
                .toEqual(GpuProcessPacketTypes.RES_ERROR)
            val badPlane3 = GpuCommandEncoder().appendCommand(GpuCommandOp.UPLOAD_TEXTURE_PLANE, resourceId = 20L, arg0 = 0, arg1 = 4, arg2 = 2, arg3 = 2)
            expect(engine.handleMessage(GpuProcessIpcMessage(id = 15L, type = GpuProcessPacketTypes.COMMAND_BATCH, clientId = "default", binaryData = badPlane3.toByteArray())).type)
                .toEqual(GpuProcessPacketTypes.RES_ERROR)

            expect(engine.handleMessage(GpuProcessIpcMessage(id = 16L, type = GpuProcessPacketTypes.CONTEXT_DESTROY, clientId = "default")).type)
                .toEqual(GpuProcessPacketTypes.RES_OK)
            val unboundBatch = GpuCommandEncoder().computeDispatch(1)
            expect(engine.handleMessage(GpuProcessIpcMessage(id = 17L, type = GpuProcessPacketTypes.COMMAND_BATCH, clientId = "default", binaryData = unboundBatch.toByteArray())).type)
                .toEqual(GpuProcessPacketTypes.RES_ERROR)
        } finally {
            engine.shutdown()
        }

        // GpuProcessClient edge branches via custom channel
        val client = GpuProcessClient("w11-client")
        expect(client.onContextLost).toBeNull()
        expect(client.onFramePresented).toBeNull()
        expect(client.onTelemetry).toBeNull()
        expect(client.isConnected).toBe(false)

        val errNoMsgCh = Wave11CustomClientChannel("w11-client", isConnected = false) { req, _ ->
            GpuProcessIpcMessage(id = req.id, type = GpuProcessPacketTypes.RES_ERROR, clientId = req.clientId, error = null)
        }
        client.attachChannel(errNoMsgCh)
        expect(client.isConnected).toBe(false)
        expect(client.hello("tok")).toBe(false)
        expect(client.lastError).toEqual("GPU handshake rejected")

        errNoMsgCh.isConnected = true
        var threwChecked = false
        try {
            client.createContext()
        } catch (_: IllegalStateException) {
            threwChecked = true
        }
        expect(threwChecked).toBe(true)

        val nullPayloadCh = Wave11CustomClientChannel("w11-client", isConnected = true) { req, _ ->
            GpuProcessIpcMessage.ok(req.id, req.clientId, BinaryValue.Null, byteArrayOf(7, 8))
        }
        client.attachChannel(nullPayloadCh)
        expect(client.hello("tok")).toBe(true)
        expect(client.createContext()).toBe(1L)
        expect(client.presentSurface(1L, ByteArray(4))).toBe(0L)
        expect(client.submitCommandBatch(ByteArray(0))).toBe(0)
        expect(client.readBuffer(1L, byteLength = 2).size).toBe(2)

        // Incoming event branches with null & invalid payloads and null/non-null listeners
        nullPayloadCh.emit(GpuProcessIpcMessage(type = "gpu.evt.unknown"))
        nullPayloadCh.emit(GpuProcessIpcMessage(type = GpuProcessPacketTypes.EVT_CONTEXT_LOST, payload = BinaryValue.Null))
        nullPayloadCh.emit(GpuProcessIpcMessage(type = GpuProcessPacketTypes.EVT_FRAME_PRESENTED, payload = BinaryValue.Null))
        nullPayloadCh.emit(
            GpuProcessIpcMessage(
                type = GpuProcessPacketTypes.EVT_FRAME_PRESENTED,
                payload = BinaryValue.ofObject(mapOf("surfaceId" to BinaryValue.ofInt64(1L)))
            )
        )
        nullPayloadCh.emit(GpuProcessIpcMessage(type = GpuProcessPacketTypes.EVT_TELEMETRY, payload = BinaryValue.Null))
        client.close()

        // InMemoryGpuProcessTransport edge branches
        val inMem = InMemoryGpuProcessTransport()
        inMem.startServer("   ") { req ->
            if (req.type == "null-boom") throw IllegalStateException()
            GpuProcessIpcMessage.ok(req.id, req.clientId)
        }
        expect(inMem.resolvedEndpoint).toEqual("in-memory-gpu")
        val ch1 = inMem.openClientSession("   ", clientId = "dup")!!
        val ch2 = inMem.openClientSession("   ", clientId = "dup")!!
        expect(ch1.isConnected).toBe(false)
        expect(ch2.isConnected).toBe(true)
        val boomReply = ch2.sendRequest(GpuProcessIpcMessage(type = "null-boom"))
        expect(boomReply.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
        inMem.stopServer()
        expect(ch2.isConnected).toBe(false)
        ch2.close()

        // GpuProcessHostBridge default submitSurfaceFrame + missing readPresentedFrame
        val mgr = GpuProcessManager(transportFactory = { InMemoryGpuProcessTransport() }, forceSoftwareForEngine = true, useInMemorySurfaces = true)
        try {
            val bridge = GpuProcessHostBridge(mgr)
            val bClient = bridge.attachClient("w11-bridge")
            val bSurf = bClient.allocSurface(2, 2)
            expect(bridge.submitSurfaceFrame(bClient, bSurf.surfaceId, ByteArray(16), 2, 2)).toBe(1)
            val missingDesc = bSurf.copy(shmName = "w11-nonexistent-ring")
            expect(bridge.readPresentedFrame(missingDesc)).toBeNull()
            bridge.detachClient("w11-bridge")
        } finally {
            mgr.shutdown()
        }

        // GpuProcessManager default constructor, already-started ensureStarted, crash window eviction, and CPU_FALLBACK escalation
        val defMgr = GpuProcessManager()
        expect(defMgr.config.swingSubprocessMode).toBe(true)
        expect(defMgr.resolvedEndpoint).toEqual("genericui-gpu")
        defMgr.detachClient("no-such-client")
        defMgr.ensureStarted()
        defMgr.ensureStarted()
        defMgr.shutdown()

        val cpuInitMgr = GpuProcessManager(
            initialConfig = GpuProcessConfig(preferHardwareVulkan = false, allowAngleFallback = false, allowSoftwareFallback = false),
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        expect(cpuInitMgr.activeBackendKind).toBe(GpuProcessBackendKind.CPU_FALLBACK)
        cpuInitMgr.shutdown()

        var clockMs = 1_000L
        val angleNoSwMgr = GpuProcessManager(
            initialConfig = GpuProcessConfig(preferHardwareVulkan = false, allowAngleFallback = true, allowSoftwareFallback = false, crashWindowMs = 5_000L),
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true,
            nowMsProvider = { clockMs }
        )
        try {
            angleNoSwMgr.ensureStarted()
            val ev1 = angleNoSwMgr.simulateCrash("angle-fail")
            expect(ev1.backendKind).toBe(GpuProcessBackendKind.CPU_FALLBACK)
            expect(ev1.degradedToCpuFallback).toBe(true)
            clockMs += 10_000L
            val ev2 = angleNoSwMgr.simulateCrash("window-evict")
            expect(ev2.backendKind).toBe(GpuProcessBackendKind.CPU_FALLBACK)
        } finally {
            angleNoSwMgr.shutdown()
        }
    }

    it("covers KNodeGpuProcessTransport edge paths and GpuProcessMain --ipc-endpoint without --software-only", timeoutMs = 20_000L) {
        val runtimeDir = Files.createTempDirectory("gpu-knode-w11-").toFile()
        val transport = KNodeGpuProcessTransport()
        try {
            expect(transport.isSupported).toBe(true)
            expect(transport.resolvedEndpoint).toBeNull()

            val ep = "gpu-knode-w11-${System.nanoTime()}"
            val started = transport.startServer(ep, runtimeDir.absolutePath) { req ->
                when (req.type) {
                    "slow" -> {
                        delay(400L)
                        GpuProcessIpcMessage.ok(req.id, req.clientId)
                    }
                    "null-boom" -> throw IllegalStateException()
                    else -> GpuProcessIpcMessage.ok(req.id, req.clientId)
                }
            }
            expect(started).toBe(true)

            val ch1 = transport.openClientSession(ep, runtimeDir.absolutePath, "c1", timeoutMs = 3_000)!!
            val ch2 = transport.openClientSession(ep, runtimeDir.absolutePath, "c2", timeoutMs = 3_000)!!

            // Explicit request.id > 0L and blank request.clientId
            val explicitReply = ch1.sendRequest(GpuProcessIpcMessage(id = 777L, type = GpuProcessPacketTypes.PING, clientId = ""))
            expect(explicitReply.type).toEqual(GpuProcessPacketTypes.RES_OK)

            // Also bind ch2 and send targeted event to c1 only
            expect(ch2.sendRequest(GpuProcessIpcMessage(type = GpuProcessPacketTypes.PING)).type).toEqual(GpuProcessPacketTypes.RES_OK)
            expect(transport.sendEventToClient("c1", GpuProcessIpcMessage(type = "evt", clientId = "c1"))).toBe(true)

            // Exception with null message on server handler
            val nullBoom = ch1.sendRequest(GpuProcessIpcMessage(type = "null-boom"))
            expect(nullBoom.type).toEqual(GpuProcessPacketTypes.RES_ERROR)

            // Close channel mid-flight to trigger failAllPending on pendingReplies
            coroutineScope {
                val pending = async {
                    ch1.sendRequest(GpuProcessIpcMessage(type = "slow"), timeoutMs = 5_000L)
                }
                delay(40L)
                ch1.close()
                val aborted = pending.await()
                expect(aborted.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
            }
            ch2.close()

            // Explicit pipe and unix socket path variants
            expect(transport.openClientSession("\\\\.\\pipe\\nonexistent-w11-${System.nanoTime()}", runtimeDir.absolutePath, "c-pipe", 100)).toBeNull()
            expect(transport.openClientSession("/tmp/nonexistent-w11-${System.nanoTime()}.sock", runtimeDir.absolutePath, "c-sock", 100)).toBeNull()

            transport.stopServer()
            expect(transport.resolvedEndpoint).toBeNotNull()
            expect(transport.broadcastEvent(GpuProcessIpcMessage(type = "evt"))).toBe(false)
        } finally {
            transport.close()
        }

        // Blank endpoint defaultRuntimeDir branch
        val blankTransport = KNodeGpuProcessTransport()
        try {
            blankTransport.startServer("   ", runtimeDir.absolutePath) { GpuProcessIpcMessage.ok(it.id, it.clientId) }
        } finally {
            blankTransport.close()
        }

        // GpuProcessMain with --ipc-endpoint (instead of --ipc-channel), no --software-only, and SURFACE_PRESENT triggering onEvent
        val mainEp = "gpu-main-w11-${System.nanoTime()}"
        val token = GpuProcessManager.generateAuthToken256Bit()
        val failure = AtomicReference<Throwable?>(null)
        val serverThread = Thread({
            try {
                GpuProcessMain.main(
                    arrayOf(
                        "--ipc-endpoint=$mainEp",
                        "--runtime-dir=${runtimeDir.absolutePath}",
                        "--auth-token=$token"
                    )
                )
            } catch (t: Throwable) {
                failure.set(t)
            }
        }, "GpuProcessMain-W11-Thread").apply {
            isDaemon = true
            start()
        }

        val clientTransport = KNodeGpuProcessTransport()
        val mainClient = GpuProcessClient("w11-main-c")
        try {
            var connected = false
            for (attempt in 0 until 80) {
                if (mainClient.connect(clientTransport, mainEp, token, runtimeDir.absolutePath, timeoutMs = 1_000)) {
                    connected = true
                    break
                }
                delay(50L)
            }
            expect(connected).toBe(true)
            val surf = mainClient.allocSurface(2, 2)
            expect(mainClient.presentSurface(surf.surfaceId, ByteArray(16))).toBe(1L)

            val shutdownCh = clientTransport.openClientSession(mainEp, runtimeDir.absolutePath, "w11-main-c", 2_000)!!
            val shutReply = shutdownCh.sendRequest(
                GpuProcessIpcMessage(type = GpuProcessPacketTypes.SHUTDOWN, clientId = "w11-main-c", authToken = token)
            )
            expect(shutReply.type).toEqual(GpuProcessPacketTypes.RES_OK)
            shutdownCh.close()
            serverThread.join(5_000L)
            expect(serverThread.isAlive).toBe(false)
            expect(failure.get()).toBeNull()
        } finally {
            mainClient.close()
            clientTransport.close()
            runtimeDir.deleteRecursively()
        }
    }
}
