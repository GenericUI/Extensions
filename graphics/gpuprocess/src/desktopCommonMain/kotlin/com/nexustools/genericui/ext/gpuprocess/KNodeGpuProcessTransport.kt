package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.knode.modules.os.KNodeOs
import com.nexustools.knode.modules.path.KNodePath
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.knode.system.io.KNodeIoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * [GpuProcessTransport] backed by `knode:extensions:ipc` ([IpcServer] / [IpcClient]) over
 * Win32 Named Pipes on Windows and owner-private Unix Domain Sockets on POSIX.
 */
@OptIn(ExperimentalAtomicApi::class)
class KNodeGpuProcessTransport(
    private val config: IpcConfig = IpcConfig(
        connectTimeoutMs = 10_000,
        maxPacketBytes = 32 * 1024 * 1024,
        pipeBufferSizeBytes = 65_536
    )
) : GpuProcessTransport {

    private class ServerSessionRecord(
        val connection: IpcConnection,
        var boundClientId: String? = null
    )

    private val lock = KNodePlatformLock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = IpcServer()
    private val serverClients = mutableListOf<ServerSessionRecord>()
    private val serverDisposables = mutableListOf<KNodeDisposable>()
    private val clientChannels = mutableListOf<KNodeClientChannel>()
    private val nextMsgId = AtomicLong(1L)
    private var lastEndpoint: String? = null

    override val isSupported: Boolean = true

    override val isServerRunning: Boolean
        get() = server.isRunning

    override val resolvedEndpoint: String?
        get() = server.address?.endpointAddress ?: lock.withLock { lastEndpoint }

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean {
        IpcExtension.registerProviders()
        val dir = runtimeDir.ifBlank { defaultRuntimeDir(endpointName) }
        val started = server.start(
            channelName = endpointName,
            runtimeDir = dir,
            config = config
        ) { conn ->
            handleServerConnection(conn, onRequest)
        }
        if (started) {
            lock.withLock {
                lastEndpoint = server.address?.endpointAddress
            }
        }
        return started
    }

    override fun stopServer() {
        val (clients, disposables) = lock.withLock {
            val c = serverClients.toList()
            val d = serverDisposables.toList()
            serverClients.clear()
            serverDisposables.clear()
            c to d
        }
        for (disp in disposables) {
            disp.dispose()
        }
        for (rec in clients) {
            rec.connection.close()
        }
        server.close()
    }

    override fun broadcastEvent(event: GpuProcessIpcMessage): Boolean {
        val targets = lock.withLock {
            serverClients.map { it.connection }.filter { !it.isClosed }
        }
        if (targets.isEmpty()) return false
        val pkt = IpcPacket(
            id = nextMsgId.fetchAndAdd(1L),
            type = PACKET_KIND_EVENT,
            channel = event.clientId,
            payload = event.toBinaryValue()
        )
        var sentAny = false
        for (conn in targets) {
            if (conn.sendPacket(pkt)) {
                sentAny = true
            }
        }
        return sentAny
    }

    override fun sendEventToClient(clientId: String, event: GpuProcessIpcMessage): Boolean {
        val targets = lock.withLock {
            serverClients.filter { it.boundClientId == clientId && !it.connection.isClosed }
                .map { it.connection }
        }
        if (targets.isEmpty()) return false
        val pkt = IpcPacket(
            id = nextMsgId.fetchAndAdd(1L),
            type = PACKET_KIND_EVENT,
            channel = clientId,
            payload = event.toBinaryValue()
        )
        var sentAny = false
        for (conn in targets) {
            if (conn.sendPacket(pkt)) {
                sentAny = true
            }
        }
        return sentAny
    }

    override fun openClientSession(
        endpointName: String,
        runtimeDir: String,
        clientId: String,
        timeoutMs: Int
    ): GpuProcessClientChannel? {
        IpcExtension.registerProviders()
        val dir = runtimeDir.ifBlank { defaultRuntimeDir(endpointName) }
        val address = resolveChannelAddress(endpointName, dir)
        val conn = IpcClient.connect(address, timeoutMs = timeoutMs, config = config) ?: return null
        val channel = KNodeClientChannel(clientId, conn)
        lock.withLock {
            lastEndpoint = address.endpointAddress
            clientChannels.add(channel)
        }
        channel.start()
        return channel
    }

    override fun close() {
        val channels = lock.withLock {
            val copy = clientChannels.toList()
            clientChannels.clear()
            copy
        }
        for (ch in channels) {
            ch.close()
        }
        stopServer()
        scope.cancel()
    }

    private fun handleServerConnection(
        conn: IpcConnection,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ) {
        val record = ServerSessionRecord(conn)
        lock.withLock {
            serverClients.add(record)
        }
        val pktDisp = conn.onPacket { pkt ->
            if (pkt.type == PACKET_KIND_REQUEST) {
                val decoded = GpuProcessIpcMessage.fromBinaryValue(pkt.payload)
                    ?: GpuProcessIpcMessage(
                        id = pkt.id,
                        type = pkt.channel,
                        payload = pkt.payload
                    )
                if (decoded.clientId.isNotBlank()) {
                    lock.withLock {
                        record.boundClientId = decoded.clientId
                    }
                }
                scope.launch {
                    val response = try {
                        onRequest(decoded)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (err: Error) {
                        throw err
                    } catch (t: Exception) {
                        GpuProcessIpcMessage.error(
                            replyToId = decoded.id,
                            message = t.message ?: t::class.simpleName ?: "GpuIpcServerError",
                            clientId = decoded.clientId
                        )
                    }
                    conn.sendPacket(
                        IpcPacket(
                            id = decoded.id,
                            type = PACKET_KIND_RESPONSE,
                            channel = decoded.clientId,
                            payload = response.toBinaryValue(),
                            replyToId = decoded.id,
                            error = response.error
                        )
                    )
                }
            }
        }
        val closeDisp = conn.onClose {
            lock.withLock {
                serverClients.remove(record)
            }
        }
        lock.withLock {
            serverDisposables.add(pktDisp)
            serverDisposables.add(closeDisp)
        }
        startReceivePump(conn)
    }

    private fun startReceivePump(conn: IpcConnection) {
        KNodeIoDispatcher.shared.submit {
            while (!conn.isClosed) {
                try {
                    conn.receivePacket(timeoutMs = 50)
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Error) {
                    throw err
                } catch (_: Exception) {
                    if (conn.isClosed) break
                }
            }
        }
    }

    private inner class KNodeClientChannel(
        override val clientId: String,
        private val conn: IpcConnection
    ) : GpuProcessClientChannel {
        private val channelLock = KNodePlatformLock()
        private val closedFlag = AtomicBoolean(false)
        private val pendingReplies = LinkedHashMap<Long, CompletableDeferred<GpuProcessIpcMessage>>()
        private val eventListeners = mutableListOf<(GpuProcessIpcMessage) -> Unit>()
        private val disposables = mutableListOf<KNodeDisposable>()

        override val isConnected: Boolean
            get() = !closedFlag.load() && !conn.isClosed

        fun start() {
            val pktDisp = conn.onPacket { pkt ->
                handleClientPacket(pkt)
            }
            val closeDisp = conn.onClose {
                failAllPending("GPU IPC connection closed.")
            }
            channelLock.withLock {
                disposables.add(pktDisp)
                disposables.add(closeDisp)
            }
            startReceivePump(conn)
        }

        override suspend fun sendRequest(
            request: GpuProcessIpcMessage,
            timeoutMs: Long
        ): GpuProcessIpcMessage {
            if (!isConnected) {
                return GpuProcessIpcMessage.error(request.id, "GPU IPC client is not connected.", clientId)
            }
            val assignedId = if (request.id > 0L) request.id else nextMsgId.fetchAndAdd(1L)
            val effectiveReq = request.copy(id = assignedId, clientId = request.clientId.ifEmpty { clientId })
            val deferred = CompletableDeferred<GpuProcessIpcMessage>()
            channelLock.withLock {
                pendingReplies[assignedId] = deferred
            }
            val pkt = IpcPacket(
                id = assignedId,
                type = PACKET_KIND_REQUEST,
                channel = effectiveReq.clientId,
                payload = effectiveReq.toBinaryValue()
            )
            if (!conn.sendPacket(pkt)) {
                channelLock.withLock {
                    pendingReplies.remove(assignedId)
                }
                return GpuProcessIpcMessage.error(
                    assignedId,
                    "Failed to transmit GPU IPC request '${effectiveReq.type}'.",
                    clientId
                )
            }
            return try {
                withTimeout(timeoutMs.coerceAtLeast(50L)) {
                    deferred.await()
                }
            } catch (t: TimeoutCancellationException) {
                channelLock.withLock {
                    pendingReplies.remove(assignedId)
                }
                GpuProcessIpcMessage.error(
                    assignedId,
                    t.message ?: "GPU IPC request timed out.",
                    clientId
                )
            } catch (e: CancellationException) {
                channelLock.withLock {
                    pendingReplies.remove(assignedId)
                }
                throw e
            } catch (err: Error) {
                channelLock.withLock {
                    pendingReplies.remove(assignedId)
                }
                throw err
            } catch (t: Exception) {
                channelLock.withLock {
                    pendingReplies.remove(assignedId)
                }
                GpuProcessIpcMessage.error(
                    assignedId,
                    t.message ?: "GPU IPC request failed.",
                    clientId
                )
            }
        }

        override fun onEvent(listener: (GpuProcessIpcMessage) -> Unit): () -> Unit {
            channelLock.withLock {
                eventListeners.add(listener)
            }
            return {
                channelLock.withLock {
                    eventListeners.remove(listener)
                }
            }
        }

        override fun close() {
            if (!closedFlag.compareAndSet(false, true)) return
            val dispCopy = channelLock.withLock {
                val d = disposables.toList()
                disposables.clear()
                eventListeners.clear()
                d
            }
            for (d in dispCopy) {
                d.dispose()
            }
            conn.close()
            failAllPending("GPU IPC client channel closed.")
        }

        private fun handleClientPacket(pkt: IpcPacket) {
            when (pkt.type) {
                PACKET_KIND_RESPONSE -> {
                    val replyId = pkt.replyToId ?: pkt.id
                    val msg = GpuProcessIpcMessage.fromBinaryValue(pkt.payload)
                        ?: GpuProcessIpcMessage(
                            id = replyId,
                            type = if (pkt.error == null) GpuProcessPacketTypes.RES_OK else GpuProcessPacketTypes.RES_ERROR,
                            clientId = pkt.channel,
                            replyToId = replyId,
                            error = pkt.error,
                            payload = pkt.payload
                        )
                    val deferred = channelLock.withLock { pendingReplies.remove(replyId) }
                    deferred?.complete(msg)
                }
                PACKET_KIND_EVENT -> {
                    val ev = GpuProcessIpcMessage.fromBinaryValue(pkt.payload)
                        ?: GpuProcessIpcMessage(
                            id = pkt.id,
                            type = pkt.channel,
                            payload = pkt.payload
                        )
                    val snapshot = channelLock.withLock { eventListeners.toList() }
                    for (listener in snapshot) {
                        listener(ev)
                    }
                }
            }
        }

        private fun failAllPending(reason: String) {
            val entries = channelLock.withLock {
                val copy = pendingReplies.entries.map { it.key to it.value }
                pendingReplies.clear()
                copy
            }
            for ((id, deferred) in entries) {
                if (!deferred.isCompleted) {
                    deferred.complete(GpuProcessIpcMessage.error(id, reason, clientId))
                }
            }
        }
    }

    private fun resolveChannelAddress(endpointName: String, runtimeDir: String): IpcChannelAddress {
        val trimmed = endpointName.trim()
        return when {
            trimmed.startsWith("\\\\.\\pipe\\") -> IpcChannelAddress(
                transportKind = IpcChannelAddress.TRANSPORT_WINDOWS_NAMED_PIPE,
                endpointAddress = trimmed
            )
            trimmed.startsWith("/") && trimmed.endsWith(".sock") -> IpcChannelAddress(
                transportKind = IpcChannelAddress.TRANSPORT_UNIX_SOCKET,
                endpointAddress = trimmed
            )
            else -> IpcChannelAddress.resolveDesktopEndpoint(
                channelName = trimmed,
                runtimeDir = runtimeDir
            )
        }
    }

    private fun defaultRuntimeDir(endpointName: String): String {
        val clean = endpointName.trim().ifEmpty { "gpu" }.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        return KNodePath.join(KNodeOs.tmpdir(), "genericui-gpu-$clean")
    }

    companion object {
        private const val PACKET_KIND_REQUEST: String = "gpu.ipc.req"
        private const val PACKET_KIND_RESPONSE: String = "gpu.ipc.res"
        private const val PACKET_KIND_EVENT: String = "gpu.ipc.evt"
    }
}
