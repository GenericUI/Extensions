package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKMemoryBarrierScope
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Multi-client GPU service engine executing isolated per-client contexts, batched binary
 * [GpuCommandEncoder] streams, compute dispatches, and [GpuSharedSurfaceRing] presentations.
 */
@OptIn(ExperimentalAtomicApi::class)
class GpuServiceEngine(
    private val expectedAuthToken: String,
    val epochId: Long = 1L,
    val backendKind: GpuProcessBackendKind = GpuProcessBackendKind.VULKAN,
    private val forceSoftwareCompute: Boolean = false,
    private val useInMemorySurfaces: Boolean = false,
    private val workerPid: Long? = null,
    private val onEvent: ((targetClientId: String?, GpuProcessIpcMessage) -> Unit)? = null,
    private val nowMsProvider: () -> Long = { KNodeEventLoop.default.hook.currentTimeMillis() }
) {
    private val lock = KNodePlatformLock()
    private val nextContextId = AtomicLong(1L)
    private val nextSurfaceId = AtomicLong(1L)
    private val authenticatedClients = LinkedHashSet<String>()
    private val namespaces = LinkedHashMap<String, GpuContextNamespace>()

    private var vkContext: VKContext = createVkContext()
    private var totalFramesPresented: Long = 0L
    private var fpsWindowStartMs: Long = nowMsProvider()
    private var fpsWindowFrames: Long = 0L
    private var currentFps: Double = 0.0
    private var crashCountSnapshot: Int = 0
    private var restartCountSnapshot: Int = 0
    private var degradedFlag: Boolean = false
    private var shutdownRequested: Boolean = false
    private val shutdownSignal = CompletableDeferred<Unit>()

    val isShutdown: Boolean
        get() = lock.withLock { shutdownRequested }

    suspend fun awaitShutdown() {
        shutdownSignal.await()
    }

    val capabilities: GpuProcessCapabilities
        get() = lock.withLock { buildCapabilitiesLocked() }

    fun updateSupervisionStats(crashCount: Int, restartCount: Int, degradedToCpuFallback: Boolean) {
        lock.withLock {
            crashCountSnapshot = crashCount
            restartCountSnapshot = restartCount
            degradedFlag = degradedToCpuFallback
        }
    }

    fun telemetrySnapshot(): GpuProcessTelemetrySnapshot = lock.withLock {
        buildTelemetryLocked()
    }

    fun activeClientIds(): Set<String> = lock.withLock { namespaces.keys.toSet() }

    fun hasNamespace(clientId: String): Boolean = lock.withLock { clientId in namespaces }

    fun handleMessage(msg: GpuProcessIpcMessage): GpuProcessIpcMessage = lock.withLock {
        if (shutdownRequested) {
            return@withLock GpuProcessIpcMessage.error(msg.id, "GPU service is shut down", msg.clientId)
        }
        val clientId = msg.clientId.ifBlank { "default" }
        return@withLock try {
            when (msg.type) {
                GpuProcessPacketTypes.HELLO -> handleHelloLocked(msg, clientId)
                GpuProcessPacketTypes.PING -> GpuProcessIpcMessage.ok(
                    replyToId = msg.id,
                    clientId = clientId,
                    payload = BinaryValue.ofObject(
                        mapOf(
                            "type" to BinaryValue.ofString(GpuProcessPacketTypes.PONG),
                            "epochId" to BinaryValue.ofInt64(epochId)
                        )
                    )
                )
                GpuProcessPacketTypes.SHUTDOWN -> {
                    shutdownLocked()
                    GpuProcessIpcMessage.ok(msg.id, clientId)
                }
                else -> {
                    if (clientId !in authenticatedClients) {
                        return@withLock GpuProcessIpcMessage.error(
                            msg.id,
                            "UNAUTHORIZED: Client '$clientId' has not completed gpu.hello handshake",
                            clientId
                        )
                    }
                    when (msg.type) {
                        GpuProcessPacketTypes.CONTEXT_CREATE -> handleContextCreateLocked(msg, clientId)
                        GpuProcessPacketTypes.CONTEXT_DESTROY -> handleContextDestroyLocked(msg, clientId)
                        GpuProcessPacketTypes.SURFACE_ALLOC -> handleSurfaceAllocLocked(msg, clientId)
                        GpuProcessPacketTypes.SURFACE_RESIZE -> handleSurfaceResizeLocked(msg, clientId)
                        GpuProcessPacketTypes.SURFACE_PRESENT -> handleSurfacePresentLocked(msg, clientId)
                        GpuProcessPacketTypes.COMMAND_BATCH -> handleCommandBatchLocked(msg, clientId)
                        GpuProcessPacketTypes.COMPUTE_DISPATCH -> handleComputeDispatchRpcLocked(msg, clientId)
                        GpuProcessPacketTypes.BUFFER_READBACK -> handleBufferReadbackLocked(msg, clientId)
                        GpuProcessPacketTypes.TELEMETRY_GET -> GpuProcessIpcMessage.ok(
                            replyToId = msg.id,
                            clientId = clientId,
                            payload = buildTelemetryLocked().toBinaryValue()
                        )
                        else -> GpuProcessIpcMessage.error(msg.id, "Unsupported GPU IPC op '${msg.type}'", clientId)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (t: Exception) {
            GpuProcessIpcMessage.error(
                replyToId = msg.id,
                message = t.message ?: t::class.simpleName ?: "GpuServiceError",
                clientId = clientId
            )
        }
    }

    fun shutdown() {
        lock.withLock {
            shutdownLocked()
        }
    }

    private fun shutdownLocked() {
        if (shutdownRequested) return
        shutdownRequested = true
        for (ns in namespaces.values) {
            ns.destroyAll(vkContext)
        }
        namespaces.clear()
        authenticatedClients.clear()
        closeVkContext(vkContext)
        shutdownSignal.complete(Unit)
    }

    private fun handleHelloLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val providedToken = msg.authToken.ifEmpty {
            msg.payload["authToken"]?.asString().orEmpty()
        }
        if (expectedAuthToken.isNotEmpty() && providedToken != expectedAuthToken) {
            return GpuProcessIpcMessage.error(
                replyToId = msg.id,
                message = "UNAUTHORIZED: Invalid GPU process auth token",
                clientId = clientId
            )
        }
        authenticatedClients.add(clientId)
        val caps = buildCapabilitiesLocked()
        return GpuProcessIpcMessage.ok(
            replyToId = msg.id,
            clientId = clientId,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "type" to BinaryValue.ofString(GpuProcessPacketTypes.READY),
                    "epochId" to BinaryValue.ofInt64(epochId),
                    "capabilities" to caps.toBinaryValue()
                )
            )
        )
    }

    private fun handleContextCreateLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val existing = namespaces[clientId]
        if (existing != null) {
            return GpuProcessIpcMessage.ok(
                replyToId = msg.id,
                clientId = clientId,
                payload = BinaryValue.ofObject(
                    mapOf(
                        "contextId" to BinaryValue.ofInt64(existing.contextId),
                        "epochId" to BinaryValue.ofInt64(epochId)
                    )
                )
            )
        }
        val ctxId = nextContextId.fetchAndAdd(1L)
        namespaces[clientId] = GpuContextNamespace(clientId, ctxId)
        return GpuProcessIpcMessage.ok(
            replyToId = msg.id,
            clientId = clientId,
            payload = BinaryValue.ofObject(
                mapOf(
                    "contextId" to BinaryValue.ofInt64(ctxId),
                    "epochId" to BinaryValue.ofInt64(epochId)
                )
            )
        )
    }

    private fun handleContextDestroyLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val ns = namespaces.remove(clientId)
        ns?.destroyAll(vkContext)
        return GpuProcessIpcMessage.ok(msg.id, clientId)
    }

    private fun getOrCreateNamespaceLocked(clientId: String): GpuContextNamespace {
        return namespaces.getOrPut(clientId) {
            GpuContextNamespace(clientId, nextContextId.fetchAndAdd(1L))
        }
    }

    private fun handleSurfaceAllocLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val ns = getOrCreateNamespaceLocked(clientId)
        val requestedId = msg.payload["surfaceId"]?.asLong(-1L) ?: -1L
        val surfaceId = if (requestedId > 0L) requestedId else nextSurfaceId.fetchAndAdd(1L)
        val width = (msg.payload["width"]?.asInt(256) ?: 256).coerceAtLeast(1)
        val height = (msg.payload["height"]?.asInt(256) ?: 256).coerceAtLeast(1)
        val slotCount = (msg.payload["slotCount"]?.asInt(2) ?: 2).coerceIn(2, 3)
        val pixelFormat = msg.payload["pixelFormat"]?.asInt(GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888)
            ?: GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888

        ns.surfaces.remove(surfaceId)?.ring?.close()

        val entry = allocateSurfaceRingLocked(
            ns = ns,
            surfaceId = surfaceId,
            width = width,
            height = height,
            slotCount = slotCount,
            pixelFormat = pixelFormat
        )
        return GpuProcessIpcMessage.ok(
            replyToId = msg.id,
            clientId = clientId,
            payload = entry.descriptor.toBinaryValue()
        )
    }

    private fun handleSurfaceResizeLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val ns = namespaces[clientId]
            ?: throw IllegalStateException("No GPU context for client '$clientId'")
        val surfaceId = msg.payload["surfaceId"]?.asLong(-1L) ?: -1L
        val existing = ns.requireSurface(surfaceId)
        val width = (msg.payload["width"]?.asInt(existing.descriptor.width) ?: existing.descriptor.width).coerceAtLeast(1)
        val height = (msg.payload["height"]?.asInt(existing.descriptor.height) ?: existing.descriptor.height).coerceAtLeast(1)
        val slotCount = existing.descriptor.slotCount
        val pixelFormat = existing.descriptor.pixelFormat

        existing.ring.close()
        ns.surfaces.remove(surfaceId)

        val entry = allocateSurfaceRingLocked(
            ns = ns,
            surfaceId = surfaceId,
            width = width,
            height = height,
            slotCount = slotCount,
            pixelFormat = pixelFormat
        )
        return GpuProcessIpcMessage.ok(
            replyToId = msg.id,
            clientId = clientId,
            payload = entry.descriptor.toBinaryValue()
        )
    }

    private fun handleSurfacePresentLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val ns = namespaces[clientId]
            ?: throw IllegalStateException("No GPU context for client '$clientId'")
        val surfaceId = msg.payload["surfaceId"]?.asLong(-1L) ?: -1L
        val entry = ns.requireSurface(surfaceId)
        val pixels = if (msg.binaryData.isNotEmpty()) {
            msg.binaryData
        } else {
            msg.payload["pixels"]?.asBytes() ?: ByteArray(entry.ring.slotByteSize)
        }
        val dirtyRects = parseDirtyRects(msg.payload["dirtyRects"])
        val seq = entry.ring.writeBackSlotAndPresent(
            pixels = pixels,
            dirtyRects = dirtyRects,
            epochId = epochId
        )
        recordFramePresentedLocked()
        onEvent?.invoke(
            clientId,
            GpuProcessIpcMessage(
                type = GpuProcessPacketTypes.EVT_FRAME_PRESENTED,
                clientId = clientId,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "surfaceId" to BinaryValue.ofInt64(surfaceId),
                        "frameSeq" to BinaryValue.ofInt64(seq),
                        "epochId" to BinaryValue.ofInt64(epochId),
                        "width" to BinaryValue.ofInt(entry.descriptor.width),
                        "height" to BinaryValue.ofInt(entry.descriptor.height)
                    )
                )
            )
        )
        return GpuProcessIpcMessage.ok(
            replyToId = msg.id,
            clientId = clientId,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "surfaceId" to BinaryValue.ofInt64(surfaceId),
                    "frameSeq" to BinaryValue.ofInt64(seq),
                    "epochId" to BinaryValue.ofInt64(epochId)
                )
            )
        )
    }

    private fun handleCommandBatchLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val ns = getOrCreateNamespaceLocked(clientId)
        val commands = GpuCommandEncoder.decodeBatch(msg.binaryData)
        var executed = 0
        for (cmd in commands) {
            executeCommandLocked(ns, cmd)
            executed++
        }
        return GpuProcessIpcMessage.ok(
            replyToId = msg.id,
            clientId = clientId,
            payload = BinaryValue.ofObject(
                mapOf(
                    "executedCommands" to BinaryValue.ofInt(executed),
                    "epochId" to BinaryValue.ofInt64(epochId)
                )
            )
        )
    }

    private fun handleComputeDispatchRpcLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val ns = namespaces[clientId]
            ?: throw IllegalStateException("No GPU context for client '$clientId'")
        val pipelineId = msg.payload["pipelineId"]?.asLong(-1L) ?: -1L
        val gx = (msg.payload["groupX"]?.asInt(1) ?: 1).coerceAtLeast(1)
        val gy = (msg.payload["groupY"]?.asInt(1) ?: 1).coerceAtLeast(1)
        val gz = (msg.payload["groupZ"]?.asInt(1) ?: 1).coerceAtLeast(1)
        if (pipelineId > 0L) {
            ns.boundPipelineId = pipelineId
        }
        if (msg.binaryData.isNotEmpty()) {
            ns.pushConstants = msg.binaryData.copyOf()
        }
        dispatchBoundComputeLocked(ns, gx, gy, gz)
        return GpuProcessIpcMessage.ok(msg.id, clientId)
    }

    private fun handleBufferReadbackLocked(msg: GpuProcessIpcMessage, clientId: String): GpuProcessIpcMessage {
        val ns = namespaces[clientId]
            ?: throw IllegalStateException("No GPU context for client '$clientId'")
        val bufferId = msg.payload["bufferId"]?.asLong(-1L) ?: -1L
        val buffer = ns.requireBuffer(bufferId)
        val offset = (msg.payload["offsetBytes"]?.asLong(0L) ?: 0L).coerceAtLeast(0L)
        val length = (msg.payload["byteLength"]?.asInt(ns.bufferSizes[bufferId] ?: 0)
            ?: (ns.bufferSizes[bufferId] ?: 0)).coerceAtLeast(0)
        val bytes = vkContext.readBufferBytes(buffer, offset, length)
        return GpuProcessIpcMessage.ok(
            replyToId = msg.id,
            clientId = clientId,
            payload = BinaryValue.ofObject(mapOf("byteLength" to BinaryValue.ofInt(bytes.size))),
            binaryData = bytes
        )
    }

    private fun executeCommandLocked(ns: GpuContextNamespace, cmd: GpuDecodedCommand) {
        when (cmd.op) {
            GpuCommandOp.CREATE_BUFFER -> {
                val size = cmd.arg0.coerceAtLeast(0)
                val usage = decodeBufferUsage(cmd.arg1)
                ns.buffers.remove(cmd.resourceId)?.let { vkContext.destroyBuffer(it) }
                val buf = vkContext.createBuffer(VKBufferDescriptor(size.toLong(), usage))
                ns.buffers[cmd.resourceId] = buf
                ns.bufferSizes[cmd.resourceId] = size
            }
            GpuCommandOp.UPDATE_BUFFER -> {
                val buf = ns.requireBuffer(cmd.resourceId)
                vkContext.writeBuffer(buf, cmd.payload, cmd.arg0.toLong().coerceAtLeast(0L))
            }
            GpuCommandOp.DESTROY_BUFFER -> {
                ns.buffers.remove(cmd.resourceId)?.let { vkContext.destroyBuffer(it) }
                ns.bufferSizes.remove(cmd.resourceId)
            }
            GpuCommandOp.CREATE_TEXTURE -> {
                val w = cmd.arg0.coerceAtLeast(1)
                val h = cmd.arg1.coerceAtLeast(1)
                val fmt = VKTextureFormat.entries.getOrNull(cmd.arg2) ?: VKTextureFormat.RGBA8_UNORM
                ns.textures.remove(cmd.resourceId)?.let { vkContext.destroyTexture(it) }
                val tex = vkContext.createTexture(VKTextureDescriptor(width = w, height = h, format = fmt))
                ns.textures[cmd.resourceId] = tex
                ns.textureDimensions[cmd.resourceId] = w to h
            }
            GpuCommandOp.UPLOAD_TEXTURE -> {
                val tex = ns.requireTexture(cmd.resourceId)
                val w = cmd.arg0.coerceAtLeast(1)
                val h = cmd.arg1.coerceAtLeast(1)
                vkContext.writeTexture(tex, w, h, cmd.payload)
                ns.textureDimensions[cmd.resourceId] = w to h
            }
            GpuCommandOp.DESTROY_TEXTURE -> {
                ns.textures.remove(cmd.resourceId)?.let { vkContext.destroyTexture(it) }
                ns.textureDimensions.remove(cmd.resourceId)
                ns.texturePlanes.keys.removeAll { it.first == cmd.resourceId }
            }
            GpuCommandOp.CREATE_SHADER_SPIRV -> {
                ns.shaders.remove(cmd.resourceId)?.let { vkContext.destroyShaderModule(it) }
                val shader = vkContext.createShaderModule(
                    GpuShaderStageSource(stage = ShaderType.COMPUTE, spirvBytes = cmd.payload)
                )
                ns.shaders[cmd.resourceId] = shader
            }
            GpuCommandOp.CREATE_COMPUTE_PIPELINE -> {
                val shader = ns.requireShader(cmd.secondaryId)
                val bindingCount = cmd.arg0.coerceAtLeast(0)
                val layouts = (0 until bindingCount).map { idx ->
                    VKBindingLayout(idx, VKBindingType.STORAGE_BUFFER)
                }
                ns.pipelines.remove(cmd.resourceId)?.let { vkContext.destroyComputePipeline(it) }
                val pipe = vkContext.createComputePipeline(
                    VKComputePipelineDescriptor(
                        computeShader = shader,
                        entryPoint = cmd.label.ifBlank { "main" },
                        bindings = layouts,
                        pushConstantSizeBytes = cmd.arg1.coerceAtLeast(0),
                        label = cmd.label.ifBlank { null }
                    )
                )
                ns.pipelines[cmd.resourceId] = pipe
            }
            GpuCommandOp.PRESENT_SURFACE_BYTES -> {
                val entry = ns.requireSurface(cmd.resourceId)
                val w = cmd.arg0
                val h = cmd.arg1
                val strideBytes = cmd.arg2
                if (cmd.payload.isNotEmpty()) {
                    val rowBytes = w * 4
                    val packed = if (w > 0 && h > 0 && strideBytes > rowBytes && cmd.payload.size >= strideBytes * h) {
                        ByteArray(rowBytes * h).also { dst ->
                            for (row in 0 until h) {
                                cmd.payload.copyInto(dst, row * rowBytes, row * strideBytes, row * strideBytes + rowBytes)
                            }
                        }
                    } else {
                        cmd.payload
                    }
                    entry.ring.writeBackSlotAndPresent(packed, emptyList(), epochId)
                    recordFramePresentedLocked()
                }
            }
            GpuCommandOp.COMPUTE_BIND -> {
                ns.requirePipeline(cmd.resourceId)
                ns.boundPipelineId = cmd.resourceId
                val decodedBindings = GpuCommandEncoder.decodeBindings(cmd.payload)
                ns.boundStorageBuffers.clear()
                for ((slot, bufferId) in decodedBindings) {
                    ns.requireBuffer(bufferId)
                    ns.boundStorageBuffers[slot] = bufferId
                }
            }
            GpuCommandOp.COMPUTE_PUSH_CONSTANTS -> {
                val off = cmd.arg0.coerceAtLeast(0)
                val needed = off + cmd.payload.size
                if (needed > ns.pushConstants.size) {
                    ns.pushConstants = ns.pushConstants.copyOf(needed)
                }
                cmd.payload.copyInto(ns.pushConstants, off)
            }
            GpuCommandOp.COMPUTE_DISPATCH -> {
                dispatchBoundComputeLocked(
                    ns = ns,
                    groupX = cmd.arg0.coerceAtLeast(1),
                    groupY = cmd.arg1.coerceAtLeast(1),
                    groupZ = cmd.arg2.coerceAtLeast(1)
                )
            }
            GpuCommandOp.MEMORY_BARRIER -> {
                val scope = VKMemoryBarrierScope.entries.getOrNull(cmd.arg0)
                    ?: VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ
                vkContext.computeMemoryBarrier(scope)
            }
            GpuCommandOp.UPLOAD_TEXTURE_PLANE -> {
                val tex = ns.requireTexture(cmd.resourceId)
                val planeIndex = cmd.arg0
                val w = cmd.arg1
                val h = cmd.arg2
                val strideBytes = cmd.arg3
                require(planeIndex >= 0) { "UPLOAD_TEXTURE_PLANE requires planeIndex >= 0 (got $planeIndex)" }
                require(w > 0 && h > 0) { "UPLOAD_TEXTURE_PLANE requires positive dimensions (${w}x$h)" }
                require(strideBytes >= w) { "UPLOAD_TEXTURE_PLANE strideBytes ($strideBytes) must be >= width ($w)" }
                val packed = unpackStridedPlaneBytes(cmd.payload, w, h, strideBytes)
                ns.texturePlanes[cmd.resourceId to planeIndex] = packed
                if (planeIndex == 0) {
                    vkContext.writeTexture(tex, w, h, packed)
                }
            }
        }
    }

    private fun unpackStridedPlaneBytes(
        payload: ByteArray,
        width: Int,
        height: Int,
        strideBytes: Int
    ): ByteArray {
        val rgbaRowBytes = width * 4
        if (strideBytes > rgbaRowBytes && payload.size >= strideBytes * height) {
            return ByteArray(rgbaRowBytes * height).also { dst ->
                for (row in 0 until height) {
                    payload.copyInto(dst, row * rgbaRowBytes, row * strideBytes, row * strideBytes + rgbaRowBytes)
                }
            }
        }
        if (strideBytes in (width + 1) until rgbaRowBytes && payload.size >= strideBytes * height) {
            return ByteArray(width * height).also { dst ->
                for (row in 0 until height) {
                    payload.copyInto(dst, row * width, row * strideBytes, row * strideBytes + width)
                }
            }
        }
        return payload
    }

    private fun dispatchBoundComputeLocked(
        ns: GpuContextNamespace,
        groupX: Int,
        groupY: Int,
        groupZ: Int
    ) {
        val pipelineId = ns.boundPipelineId
            ?: throw IllegalStateException("No compute pipeline bound for client '${ns.clientId}'")
        val pipeline = ns.requirePipeline(pipelineId)
        val entries = ns.boundStorageBuffers.entries
            .sortedBy { it.key }
            .map { (slot, bufId) -> VKBindGroupEntry(slot, buffer = ns.requireBuffer(bufId)) }
        val bindGroup = vkContext.createBindGroup(VKBindGroupDescriptor(entries))
        try {
            vkContext.beginComputePass("gpuprocess-${ns.clientId}")
            vkContext.bindComputePipeline(pipeline)
            vkContext.bindComputeGroup(0, bindGroup)
            if (ns.pushConstants.isNotEmpty()) {
                vkContext.pushComputeConstants(0, ns.pushConstants)
            }
            vkContext.dispatchCompute(groupX, groupY, groupZ)
            vkContext.endComputePass()
            vkContext.flushAndWaitCompute()
        } finally {
            vkContext.destroyBindGroup(bindGroup)
        }
    }

    private fun allocateSurfaceRingLocked(
        ns: GpuContextNamespace,
        surfaceId: Long,
        width: Int,
        height: Int,
        slotCount: Int,
        pixelFormat: Int
    ): GpuContextNamespace.SurfaceEntry {
        val strideBytes = width * 4
        val shmName = "gush-${epochId}-${ns.contextId}-${surfaceId}-${width}x${height}"
        val ring = GpuSharedSurfaceRing.create(
            name = shmName,
            width = width,
            height = height,
            strideBytes = strideBytes,
            pixelFormat = pixelFormat,
            slotCount = slotCount,
            epochId = epochId,
            inMemoryOnly = useInMemorySurfaces,
            unlinkOnClose = true
        )
        val desc = GpuSharedSurfaceDescriptor(
            surfaceId = surfaceId,
            clientId = ns.clientId,
            shmName = shmName,
            sharedHandleMode = ring.sharedHandleMode,
            osHandleToken = ring.osHandleToken,
            width = width,
            height = height,
            strideBytes = strideBytes,
            pixelFormat = pixelFormat,
            slotCount = slotCount,
            epochId = epochId
        )
        val entry = GpuContextNamespace.SurfaceEntry(surfaceId, desc, ring)
        ns.surfaces[surfaceId] = entry
        return entry
    }

    private fun recordFramePresentedLocked() {
        totalFramesPresented++
        fpsWindowFrames++
        val now = nowMsProvider()
        val elapsed = now - fpsWindowStartMs
        if (elapsed >= 250L) {
            currentFps = (fpsWindowFrames.toDouble() * 1000.0) / elapsed.toDouble()
            fpsWindowStartMs = now
            fpsWindowFrames = 0L
        } else if (currentFps == 0.0 && elapsed > 0L) {
            currentFps = (fpsWindowFrames.toDouble() * 1000.0) / elapsed.toDouble()
        }
    }

    private fun buildCapabilitiesLocked(): GpuProcessCapabilities {
        val info = vkContext.contextInfo
        val handleMode = if (useInMemorySurfaces) {
            GpuSharedHandleMode.IN_MEMORY
        } else {
            GpuPlatformSurfaceBridge.preferredSharedHandleMode()
        }
        return GpuProcessCapabilities(
            executionMode = if (degradedFlag) GpuExecutionMode.SOFTWARE else info.computeExecutionMode,
            backendKind = backendKind,
            adapterName = info.adapterName.ifBlank { info.deviceName },
            gpuDeviceType = info.gpuDeviceType,
            sharedHandleMode = handleMode,
            estimatedVramBytes = 0L,
            computeSupported = info.computeCapabilities.computeSupported,
            maxWorkGroupSizeX = info.computeCapabilities.maxWorkGroupSizeX,
            maxStorageBufferRangeBytes = info.computeCapabilities.maxStorageBufferRangeBytes
        )
    }

    private fun buildTelemetryLocked(): GpuProcessTelemetrySnapshot {
        val caps = buildCapabilitiesLocked()
        var surfaceCount = 0
        var usedResourceBytes = 0L
        for (ns in namespaces.values) {
            surfaceCount += ns.surfaces.size
            usedResourceBytes += ns.estimatedResourceBytes()
        }
        val vramDisplay = if (caps.estimatedVramBytes > 0L) caps.estimatedVramBytes else usedResourceBytes
        return GpuProcessTelemetrySnapshot(
            executionMode = caps.executionMode,
            backendKind = caps.backendKind,
            adapterName = caps.adapterName,
            gpuDeviceType = caps.gpuDeviceType,
            sharedHandleMode = caps.sharedHandleMode,
            estimatedVramBytes = vramDisplay,
            fps = currentFps,
            epochId = epochId,
            crashCount = crashCountSnapshot,
            restartCount = restartCountSnapshot,
            activeClientCount = namespaces.size,
            activeSurfaceCount = surfaceCount,
            totalFramesPresented = totalFramesPresented,
            degradedToCpuFallback = degradedFlag,
            workerPid = workerPid
        )
    }

    private fun createVkContext(): VKContext {
        val forceSw = forceSoftwareCompute ||
            backendKind == GpuProcessBackendKind.SWIFTSHADER ||
            backendKind == GpuProcessBackendKind.CPU_FALLBACK
        return GpuComputeFactory.createComputeContext(forceSoftware = forceSw)
    }

    private fun decodeBufferUsage(usageMask: Int): Set<VKBufferUsage> {
        if (usageMask == 0) {
            return setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST)
        }
        val out = LinkedHashSet<VKBufferUsage>()
        for (u in VKBufferUsage.entries) {
            if ((usageMask and (1 shl u.ordinal)) != 0) {
                out.add(u)
            }
        }
        return if (out.isEmpty()) setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST) else out
    }

    private fun parseDirtyRects(raw: BinaryValue?): List<GpuDirtyRect> {
        if (raw == null || !raw.isArray) return emptyList()
        val list = raw.arrayElements
        val out = ArrayList<GpuDirtyRect>(list.size)
        for (item in list) {
            if (!item.isObject && !item.isMap) continue
            out.add(
                GpuDirtyRect(
                    x = item["x"]?.asInt(0) ?: 0,
                    y = item["y"]?.asInt(0) ?: 0,
                    width = item["width"]?.asInt(0) ?: 0,
                    height = item["height"]?.asInt(0) ?: 0
                )
            )
        }
        return out
    }

    private fun closeVkContext(ctx: VKContext) {
        PlatformGpuProcessSupport.closeComputeContext(ctx)
    }
}
