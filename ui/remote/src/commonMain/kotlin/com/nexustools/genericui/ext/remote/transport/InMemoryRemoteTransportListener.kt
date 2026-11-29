package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.io.KNodeDisposable

/**
 * In-memory [RemoteTransportListener] paired with [InMemoryRemoteTransportRegistry].
 */
class InMemoryRemoteTransportListener(
    val endpointName: String
) : RemoteTransportListener {

    private val lock = PlatformReentrantLock()
    private var listeningFlag: Boolean = true
    private var disposedFlag: Boolean = false
    private val connectionListeners = mutableListOf<(RemoteTransportConnection) -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val pendingConnections = ArrayDeque<RemoteTransportConnection>()

    override val isListening: Boolean
        get() = lock.withLock { listeningFlag && !disposedFlag }

    override val boundPort: Int = 0

    override val boundAddress: String = "in-memory://$endpointName"

    override val isDisposed: Boolean
        get() = lock.withLock { disposedFlag }

    internal fun acceptClient(): InMemoryRemoteTransportConnection {
        check(isListening) { "InMemoryRemoteTransportListener '$endpointName' is closed." }
        val pair = InMemoryRemoteTransportPair(endpointName)
        val snapshot = lock.withLock {
            if (connectionListeners.isEmpty()) {
                pendingConnections.addLast(pair.server)
                emptyList()
            } else {
                connectionListeners.toList()
            }
        }
        for (listener in snapshot) {
            listener(pair.server)
        }
        return pair.client
    }

    override fun onConnection(listener: (RemoteTransportConnection) -> Unit): KNodeDisposable {
        val pending = lock.withLock {
            connectionListeners.add(listener)
            if (pendingConnections.isNotEmpty()) {
                pendingConnections.toList().also { pendingConnections.clear() }
            } else {
                emptyList()
            }
        }
        for (conn in pending) {
            listener(conn)
        }
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                if (isDisposed) return
                isDisposed = true
                lock.withLock { connectionListeners.remove(listener) }
            }
        }
    }

    override fun onError(listener: (Throwable) -> Unit): KNodeDisposable {
        lock.withLock { errorListeners.add(listener) }
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                if (isDisposed) return
                isDisposed = true
                lock.withLock { errorListeners.remove(listener) }
            }
        }
    }

    override fun close() {
        lock.withLock {
            if (disposedFlag) return
            listeningFlag = false
            disposedFlag = true
            connectionListeners.clear()
            errorListeners.clear()
            pendingConnections.clear()
        }
        InMemoryRemoteTransportRegistry.unregister(endpointName, this)
    }
}
