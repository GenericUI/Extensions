package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Client-side proxy used by host UI, WebView workers, Canvas2D/3D, and Media consumers to submit
 * GPU commands, allocate/present shared surface rings, and react to GPU context loss events.
 */
@OptIn(ExperimentalAtomicApi::class)
class GpuProcessClient(
    val clientId: String
) {
    private val lock = KNodePlatformLock()
    private val nextRequestId = AtomicLong(1L)
    private val authenticatedFlag = AtomicBoolean(false)
    private var channel: GpuProcessClientChannel? = null
    private var unbindEvent: (() -> Unit)? = null
    private var activeAuthToken: String = ""

    var currentEpochId: Long = 0L
        private set

    var capabilities: GpuProcessCapabilities? = null
        private set

    var lastError: String? = null
        private set

    var onContextLost: ((GpuContextLostEvent) -> Unit)? = null
    var onFramePresented: ((GpuFramePresentedEvent) -> Unit)? = null
    var onTelemetry: ((GpuProcessTelemetrySnapshot) -> Unit)? = null

    val isConnected: Boolean
        get() = lock.withLock { channel?.isConnected == true }

    val isAuthenticated: Boolean
        get() = authenticatedFlag.load() && isConnected

    suspend fun connect(
        transport: GpuProcessTransport,
        endpointName: String,
        authToken: String,
        runtimeDir: String = "",
        timeoutMs: Int = 5_000
    ): Boolean {
        val opened = transport.openClientSession(
            endpointName = endpointName,
            runtimeDir = runtimeDir,
            clientId = clientId,
            timeoutMs = timeoutMs
        ) ?: run {
            lastError = "Failed to open GPU IPC session to '$endpointName'"
            return false
        }
        attachChannel(opened)
        return hello(authToken)
    }

    internal fun attachChannel(newChannel: GpuProcessClientChannel) {
        val prev = lock.withLock {
            unbindEvent?.invoke()
            unbindEvent = null
            val old = channel
            channel = newChannel
            authenticatedFlag.store(false)
            old
        }
        prev?.close()
        val disp = newChannel.onEvent { event ->
            handleIncomingEvent(event)
        }
        lock.withLock {
            unbindEvent = disp
        }
    }

    suspend fun hello(authToken: String): Boolean {
        activeAuthToken = authToken
        val reply = sendRawRequest(
            GpuProcessIpcMessage(
                id = nextRequestId.fetchAndAdd(1L),
                type = GpuProcessPacketTypes.HELLO,
                clientId = clientId,
                authToken = authToken,
                payload = BinaryValue.ofObject(mapOf("authToken" to BinaryValue.ofString(authToken)))
            )
        )
        if (reply.type == GpuProcessPacketTypes.RES_ERROR || reply.error != null) {
            authenticatedFlag.store(false)
            lastError = reply.error ?: "GPU handshake rejected"
            return false
        }
        currentEpochId = reply.payload["epochId"]?.asLong(currentEpochId) ?: currentEpochId
        capabilities = GpuProcessCapabilities.fromBinaryValue(reply.payload["capabilities"])
        authenticatedFlag.store(true)
        lastError = null
        return true
    }

    suspend fun createContext(): Long {
        val reply = sendChecked(
            type = GpuProcessPacketTypes.CONTEXT_CREATE,
            payload = BinaryValue.Null
        )
        currentEpochId = reply.payload["epochId"]?.asLong(currentEpochId) ?: currentEpochId
        return reply.payload["contextId"]?.asLong(1L) ?: 1L
    }

    suspend fun destroyContext() {
        sendChecked(
            type = GpuProcessPacketTypes.CONTEXT_DESTROY,
            payload = BinaryValue.Null
        )
    }

    suspend fun allocSurface(
        width: Int,
        height: Int,
        surfaceId: Long = -1L,
        slotCount: Int = 2,
        pixelFormat: Int = GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888
    ): GpuSharedSurfaceDescriptor {
        val fields = linkedMapOf<String, BinaryValue>(
            "width" to BinaryValue.ofInt(width),
            "height" to BinaryValue.ofInt(height),
            "slotCount" to BinaryValue.ofInt(slotCount),
            "pixelFormat" to BinaryValue.ofInt(pixelFormat)
        )
        if (surfaceId > 0L) {
            fields["surfaceId"] = BinaryValue.ofInt64(surfaceId)
        }
        val reply = sendChecked(
            type = GpuProcessPacketTypes.SURFACE_ALLOC,
            payload = BinaryValue.ofObject(fields)
        )
        return GpuSharedSurfaceDescriptor.fromBinaryValue(reply.payload)
            ?: throw IllegalStateException("GPU service returned invalid surface descriptor")
    }

    suspend fun resizeSurface(surfaceId: Long, width: Int, height: Int): GpuSharedSurfaceDescriptor {
        val reply = sendChecked(
            type = GpuProcessPacketTypes.SURFACE_RESIZE,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "surfaceId" to BinaryValue.ofInt64(surfaceId),
                    "width" to BinaryValue.ofInt(width),
                    "height" to BinaryValue.ofInt(height)
                )
            )
        )
        return GpuSharedSurfaceDescriptor.fromBinaryValue(reply.payload)
            ?: throw IllegalStateException("GPU service returned invalid resized surface descriptor")
    }

    suspend fun presentSurface(
        surfaceId: Long,
        pixels: ByteArray,
        dirtyRects: List<GpuDirtyRect> = emptyList()
    ): Long {
        val dirtyArray = dirtyRects.map { r ->
            BinaryValue.ofObject(
                linkedMapOf(
                    "x" to BinaryValue.ofInt(r.x),
                    "y" to BinaryValue.ofInt(r.y),
                    "width" to BinaryValue.ofInt(r.width),
                    "height" to BinaryValue.ofInt(r.height)
                )
            )
        }
        val reply = sendChecked(
            type = GpuProcessPacketTypes.SURFACE_PRESENT,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "surfaceId" to BinaryValue.ofInt64(surfaceId),
                    "dirtyRects" to BinaryValue.ofArray(dirtyArray)
                )
            ),
            binaryData = pixels
        )
        return reply.payload["frameSeq"]?.asLong(0L) ?: 0L
    }

    suspend fun submitCommandBatch(encoder: GpuCommandEncoder): Int =
        submitCommandBatch(encoder.toByteArray())

    suspend fun submitCommandBatch(batchBytes: ByteArray): Int {
        val reply = sendChecked(
            type = GpuProcessPacketTypes.COMMAND_BATCH,
            payload = BinaryValue.Null,
            binaryData = batchBytes
        )
        return reply.payload["executedCommands"]?.asInt(0) ?: 0
    }

    suspend fun dispatchCompute(
        pipelineId: Long,
        groupX: Int,
        groupY: Int = 1,
        groupZ: Int = 1,
        pushConstants: ByteArray = ByteArray(0)
    ) {
        sendChecked(
            type = GpuProcessPacketTypes.COMPUTE_DISPATCH,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "pipelineId" to BinaryValue.ofInt64(pipelineId),
                    "groupX" to BinaryValue.ofInt(groupX),
                    "groupY" to BinaryValue.ofInt(groupY),
                    "groupZ" to BinaryValue.ofInt(groupZ)
                )
            ),
            binaryData = pushConstants
        )
    }

    suspend fun readBuffer(bufferId: Long, offsetBytes: Long = 0L, byteLength: Int): ByteArray {
        val reply = sendChecked(
            type = GpuProcessPacketTypes.BUFFER_READBACK,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "bufferId" to BinaryValue.ofInt64(bufferId),
                    "offsetBytes" to BinaryValue.ofInt64(offsetBytes),
                    "byteLength" to BinaryValue.ofInt(byteLength)
                )
            )
        )
        return reply.binaryData
    }

    suspend fun fetchTelemetry(): GpuProcessTelemetrySnapshot {
        val reply = sendChecked(
            type = GpuProcessPacketTypes.TELEMETRY_GET,
            payload = BinaryValue.Null
        )
        return GpuProcessTelemetrySnapshot.fromBinaryValue(reply.payload)
    }

    suspend fun ping(): Boolean {
        val reply = sendRawRequest(
            GpuProcessIpcMessage(
                id = nextRequestId.fetchAndAdd(1L),
                type = GpuProcessPacketTypes.PING,
                clientId = clientId,
                authToken = activeAuthToken
            )
        )
        return reply.type == GpuProcessPacketTypes.RES_OK && reply.error == null
    }

    internal fun notifyContextLost(event: GpuContextLostEvent) {
        currentEpochId = event.epochId
        authenticatedFlag.store(false)
        onContextLost?.invoke(event)
    }

    fun close() {
        val ch = lock.withLock {
            unbindEvent?.invoke()
            unbindEvent = null
            val old = channel
            channel = null
            authenticatedFlag.store(false)
            old
        }
        ch?.close()
    }

    private suspend fun sendChecked(
        type: String,
        payload: BinaryValue,
        binaryData: ByteArray = ByteArray(0)
    ): GpuProcessIpcMessage {
        val reply = sendRawRequest(
            GpuProcessIpcMessage(
                id = nextRequestId.fetchAndAdd(1L),
                type = type,
                clientId = clientId,
                authToken = activeAuthToken,
                payload = payload,
                binaryData = binaryData
            )
        )
        if (reply.type == GpuProcessPacketTypes.RES_ERROR || reply.error != null) {
            val err = reply.error ?: "GPU request '$type' failed"
            lastError = err
            throw IllegalStateException(err)
        }
        return reply
    }

    private suspend fun sendRawRequest(req: GpuProcessIpcMessage): GpuProcessIpcMessage {
        val ch = lock.withLock { channel }
            ?: return GpuProcessIpcMessage.error(req.id, "GPU client '$clientId' is not connected", clientId)
        return ch.sendRequest(req)
    }

    private fun handleIncomingEvent(event: GpuProcessIpcMessage) {
        when (event.type) {
            GpuProcessPacketTypes.EVT_CONTEXT_LOST -> {
                val parsed = GpuContextLostEvent.fromBinaryValue(event.payload) ?: return
                notifyContextLost(parsed)
            }
            GpuProcessPacketTypes.EVT_FRAME_PRESENTED -> {
                val parsed = GpuFramePresentedEvent.fromBinaryValue(event.payload) ?: return
                onFramePresented?.invoke(parsed)
            }
            GpuProcessPacketTypes.EVT_TELEMETRY -> {
                val parsed = GpuProcessTelemetrySnapshot.fromBinaryValue(event.payload)
                onTelemetry?.invoke(parsed)
            }
        }
    }
}
