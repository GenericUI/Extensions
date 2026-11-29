package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.api.KNodeNetServer
import com.nexustools.knode.io.KNodeDisposable

/**
 * [RemoteTransportListener] wrapping a `knode:modules:net` or `knode:modules:tls` [KNodeNetServer].
 */
class NetServerRemoteTransportListener(
    private val server: KNodeNetServer,
    private val scheme: String = "tcp"
) : RemoteTransportListener {

    private val lock = PlatformReentrantLock()
    private var disposedFlag: Boolean = false
    private val connectionListeners = mutableListOf<(RemoteTransportConnection) -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val pendingConnections = ArrayDeque<RemoteTransportConnection>()

    private val connSub: KNodeDisposable
    private val errSub: KNodeDisposable

    init {
        connSub = server.onConnection { socket ->
            val addr = socket.remoteAddress ?: "peer"
            val port = socket.remotePort ?: 0
            val conn = NetSocketRemoteTransportConnection(socket, "$scheme://$addr:$port")
            val listeners = lock.withLock {
                if (disposedFlag) {
                    conn.close()
                    return@onConnection
                }
                if (connectionListeners.isEmpty()) {
                    pendingConnections.addLast(conn)
                    emptyList()
                } else {
                    connectionListeners.toList()
                }
            }
            for (cb in listeners) {
                cb(conn)
            }
        }
        errSub = server.onError { err ->
            val errs = lock.withLock { errorListeners.toList() }
            for (cb in errs) {
                cb(err)
            }
        }
    }

    override val isListening: Boolean
        get() = lock.withLock { !disposedFlag && server.listening }

    override val boundPort: Int
        get() = server.address()?.port ?: 0

    override val boundAddress: String
        get() {
            val addr = server.address()
            return if (addr != null) "$scheme://${addr.address}:${addr.port}" else "$scheme://0.0.0.0:0"
        }

    override val isDisposed: Boolean
        get() = lock.withLock { disposedFlag }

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
        val shouldClose = lock.withLock {
            if (disposedFlag) false else {
                disposedFlag = true
                true
            }
        }
        if (!shouldClose) return
        connSub.dispose()
        errSub.dispose()
        server.close()
        lock.withLock {
            connectionListeners.clear()
            errorListeners.clear()
            pendingConnections.clear()
        }
    }
}
