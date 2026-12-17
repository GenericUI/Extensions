package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.websockets.client.WebSocketClient
import kotlinx.coroutines.CancellationException

/**
 * Cross-platform [RemoteTransportConnection] backed by `knode:extensions:websockets:client`
 * ([WebSocketClient]) exchanging binary WebSocket frames.
 */
class WebSocketClientRemoteTransportConnection(
    private val wsClient: WebSocketClient,
    override val transportDescription: String = "ws://${wsClient.url}"
) : RemoteTransportConnection {

    private val lock = PlatformReentrantLock()
    private var closedFlag: Boolean = false
    private val frameListeners = mutableListOf<(RemoteProtocolFrame) -> Unit>()
    private val closeListeners = mutableListOf<() -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()

    init {
        wsClient.onBinary { bytes ->
            try {
                val frame = RemoteFrameCodec.decodeFrameBody(bytes)
                val snapshot = lock.withLock { frameListeners.toList() }
                for (listener in snapshot) {
                    listener(frame)
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                dispatchError(t)
            }
        }
        wsClient.onClose { _, _, _ ->
            handleClosed()
        }
        wsClient.onError { err ->
            dispatchError(err)
        }
    }

    override val isOpen: Boolean
        get() = lock.withLock { !closedFlag && wsClient.isOpen }

    override val isDisposed: Boolean
        get() = lock.withLock { closedFlag }

    override fun sendFrame(frame: RemoteProtocolFrame) {
        if (!isOpen) return
        val body = RemoteFrameCodec.encodeFrameBody(frame)
        wsClient.send(body)
    }

    override fun onFrame(listener: (RemoteProtocolFrame) -> Unit): KNodeDisposable {
        lock.withLock { frameListeners.add(listener) }
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                if (isDisposed) return
                isDisposed = true
                lock.withLock { frameListeners.remove(listener) }
            }
        }
    }

    override fun onClose(listener: () -> Unit): KNodeDisposable {
        val alreadyClosed = lock.withLock {
            if (closedFlag) true else {
                closeListeners.add(listener)
                false
            }
        }
        if (alreadyClosed) listener()
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                if (isDisposed) return
                isDisposed = true
                lock.withLock { closeListeners.remove(listener) }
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
            if (closedFlag) false else {
                closedFlag = true
                true
            }
        }
        if (!shouldClose) return
        wsClient.close()
        handleClosed()
    }

    private fun handleClosed() {
        val closes = lock.withLock {
            closedFlag = true
            closeListeners.toList().also {
                closeListeners.clear()
                frameListeners.clear()
                errorListeners.clear()
            }
        }
        for (cb in closes) {
            cb()
        }
    }

    private fun dispatchError(err: Throwable) {
        val errs = lock.withLock { errorListeners.toList() }
        for (cb in errs) {
            cb(err)
        }
    }
}
