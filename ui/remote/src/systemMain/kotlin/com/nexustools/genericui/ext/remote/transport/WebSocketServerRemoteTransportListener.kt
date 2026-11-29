package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.websockets.server.WebSocketServer

/**
 * [RemoteTransportListener] backed by `knode:extensions:websockets:server` [WebSocketServer].
 */
class WebSocketServerRemoteTransportListener(
    private val wsServer: WebSocketServer,
    private val resolvedPort: Int,
    private val scheme: String = "ws"
) : RemoteTransportListener {

    private val lock = PlatformReentrantLock()
    private var disposedFlag: Boolean = false
    private val connectionListeners = mutableListOf<(RemoteTransportConnection) -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val pendingConnections = ArrayDeque<RemoteTransportConnection>()

    private val connSub: KNodeDisposable
    private val errSub: KNodeDisposable

    init {
        connSub = wsServer.onConnection { wsConn, _ ->
            val conn = WebSocketServerRemoteTransportConnection(wsConn)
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
        errSub = wsServer.onError { err ->
            val errs = lock.withLock { errorListeners.toList() }
            for (cb in errs) {
                cb(err)
            }
        }
    }

    override val isListening: Boolean
        get() = lock.withLock { !disposedFlag && wsServer.listening }

    override val boundPort: Int
        get() = wsServer.address()?.port ?: resolvedPort

    override val boundAddress: String
        get() {
            val addr = wsServer.address()
            val p = addr?.port ?: resolvedPort
            val h = addr?.address ?: "127.0.0.1"
            val path = wsServer.options.path ?: "/remote"
            return "$scheme://$h:$p$path"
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
        wsServer.close()
        lock.withLock {
            connectionListeners.clear()
            errorListeners.clear()
            pendingConnections.clear()
        }
    }
}
