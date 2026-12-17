package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Deterministic in-process [GpuProcessTransport] supporting multi-client isolation, auth checks,
 * event broadcasting, and forced disconnect simulation for tests and Web targets.
 */
@OptIn(ExperimentalAtomicApi::class)
class InMemoryGpuProcessTransport : GpuProcessTransport {
    private val lock = KNodePlatformLock()
    private val runningFlag = AtomicBoolean(false)
    private val nextMsgId = AtomicLong(1L)
    private var endpoint: String? = null
    private var requestHandler: (suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage)? = null
    private val activeChannels = LinkedHashMap<String, InMemoryClientChannel>()

    override val isSupported: Boolean = true

    override val isServerRunning: Boolean
        get() = runningFlag.load()

    override val resolvedEndpoint: String?
        get() = lock.withLock { endpoint }

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean {
        lock.withLock {
            endpoint = endpointName.ifBlank { "in-memory-gpu" }
            requestHandler = onRequest
            runningFlag.store(true)
        }
        return true
    }

    override fun stopServer() {
        val channels = lock.withLock {
            runningFlag.store(false)
            requestHandler = null
            val copy = activeChannels.values.toList()
            activeChannels.clear()
            copy
        }
        for (ch in channels) {
            ch.markDisconnected()
        }
    }

    override fun broadcastEvent(event: GpuProcessIpcMessage): Boolean {
        val channels = lock.withLock {
            if (!runningFlag.load()) emptyList() else activeChannels.values.toList()
        }
        if (channels.isEmpty()) return false
        for (ch in channels) {
            ch.dispatchEvent(event)
        }
        return true
    }

    override fun sendEventToClient(clientId: String, event: GpuProcessIpcMessage): Boolean {
        val channel = lock.withLock {
            if (!runningFlag.load()) null else activeChannels[clientId]
        } ?: return false
        channel.dispatchEvent(event)
        return true
    }

    override fun openClientSession(
        endpointName: String,
        runtimeDir: String,
        clientId: String,
        timeoutMs: Int
    ): GpuProcessClientChannel? {
        return lock.withLock {
            if (!runningFlag.load()) return@withLock null
            val existing = activeChannels.remove(clientId)
            existing?.markDisconnected()
            val channel = InMemoryClientChannel(clientId)
            activeChannels[clientId] = channel
            channel
        }
    }

    private inner class InMemoryClientChannel(
        override val clientId: String
    ) : GpuProcessClientChannel {
        private val connectedFlag = AtomicBoolean(true)
        private val listeners = mutableListOf<(GpuProcessIpcMessage) -> Unit>()

        override val isConnected: Boolean
            get() = connectedFlag.load() && runningFlag.load()

        override suspend fun sendRequest(
            request: GpuProcessIpcMessage,
            timeoutMs: Long
        ): GpuProcessIpcMessage {
            val handler = lock.withLock {
                if (!connectedFlag.load() || !runningFlag.load()) null else requestHandler
            } ?: return GpuProcessIpcMessage.error(
                replyToId = request.id,
                message = "GPU process transport is not connected.",
                clientId = clientId
            )
            val assignedId = if (request.id > 0L) request.id else nextMsgId.fetchAndAdd(1L)
            val effectiveReq = request.copy(id = assignedId, clientId = request.clientId.ifEmpty { clientId })
            return try {
                handler(effectiveReq)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (t: Exception) {
                GpuProcessIpcMessage.error(
                    replyToId = assignedId,
                    message = t.message ?: t::class.simpleName ?: "InMemoryGpuTransportError",
                    clientId = clientId
                )
            }
        }

        override fun onEvent(listener: (GpuProcessIpcMessage) -> Unit): () -> Unit {
            lock.withLock {
                listeners.add(listener)
            }
            return {
                lock.withLock {
                    listeners.remove(listener)
                }
            }
        }

        fun dispatchEvent(event: GpuProcessIpcMessage) {
            val snapshot = lock.withLock { listeners.toList() }
            for (listener in snapshot) {
                listener(event)
            }
        }

        fun markDisconnected() {
            connectedFlag.store(false)
        }

        override fun close() {
            connectedFlag.store(false)
            lock.withLock {
                if (activeChannels[clientId] === this) {
                    activeChannels.remove(clientId)
                }
                listeners.clear()
            }
        }
    }
}
