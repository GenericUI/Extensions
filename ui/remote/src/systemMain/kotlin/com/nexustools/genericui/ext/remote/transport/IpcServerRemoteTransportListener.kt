package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcServer

/**
 * [RemoteTransportListener] backed by `knode:extensions:ipc` [IpcServer].
 */
class IpcServerRemoteTransportListener(
    private val ipcServer: IpcServer,
    val channelAddress: IpcChannelAddress
) : RemoteTransportListener {

    private val lock = PlatformReentrantLock()
    private var disposedFlag: Boolean = false
    private val connectionListeners = mutableListOf<(RemoteTransportConnection) -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val pendingConnections = ArrayDeque<RemoteTransportConnection>()

    override val isListening: Boolean
        get() = lock.withLock { !disposedFlag && ipcServer.isRunning }

    override val boundPort: Int = 0

    override val boundAddress: String = "ipc://${channelAddress.endpointAddress}"

    override val isDisposed: Boolean
        get() = lock.withLock { disposedFlag }

    internal fun onRawIpcConnected(raw: IpcConnection) {
        val conn = IpcRemoteTransportConnection(raw, boundAddress)
        val listeners = lock.withLock {
            if (disposedFlag) {
                conn.close()
                return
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
        ipcServer.close()
        lock.withLock {
            connectionListeners.clear()
            errorListeners.clear()
            pendingConnections.clear()
        }
    }
}
