package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.websockets.server.WebSocketConnection
import kotlinx.coroutines.CancellationException

/**
 * Server-side [RemoteTransportConnection] wrapping `knode:extensions:websockets:server` [WebSocketConnection].
 */
class WebSocketServerRemoteTransportConnection(
    private val wsConnection: WebSocketConnection,
    override val transportDescription: String = "ws-server://${wsConnection.remoteAddress ?: "client"}:${wsConnection.remotePort ?: 0}"
) : RemoteTransportConnection {

    private val lock = PlatformReentrantLock()
    private var closedFlag: Boolean = !wsConnection.isOpen
    private val frameListeners = mutableListOf<(RemoteProtocolFrame) -> Unit>()
    private val closeListeners = mutableListOf<() -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val bufferedFrames = ArrayDeque<RemoteProtocolFrame>()

    private val binSub: KNodeDisposable
    private val closeSub: KNodeDisposable
    private val errSub: KNodeDisposable

    init {
        binSub = wsConnection.onBinary { bytes ->
            try {
                val frame = RemoteFrameCodec.decodeFrameBody(bytes)
                deliverFrame(frame)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                dispatchError(t)
            }
        }
        closeSub = wsConnection.onClose { _, _, _ ->
            handleClosed()
        }
        errSub = wsConnection.onError { err ->
            dispatchError(err)
        }
    }

    override val isOpen: Boolean
        get() = lock.withLock { !closedFlag && wsConnection.isOpen }

    override val isDisposed: Boolean
        get() = lock.withLock { closedFlag }

    override fun sendFrame(frame: RemoteProtocolFrame) {
        if (!isOpen) return
        val body = RemoteFrameCodec.encodeFrameBody(frame)
        wsConnection.send(body)
    }

    override fun onFrame(listener: (RemoteProtocolFrame) -> Unit): KNodeDisposable {
        val pending = lock.withLock {
            frameListeners.add(listener)
            if (bufferedFrames.isNotEmpty()) {
                bufferedFrames.toList().also { bufferedFrames.clear() }
            } else {
                emptyList()
            }
        }
        for (f in pending) {
            listener(f)
        }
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
        binSub.dispose()
        closeSub.dispose()
        errSub.dispose()
        wsConnection.close()
        notifyClosedListeners()
    }

    private fun deliverFrame(frame: RemoteProtocolFrame) {
        val listeners = lock.withLock {
            if (closedFlag) return
            if (frameListeners.isEmpty()) {
                bufferedFrames.addLast(frame)
                return
            }
            frameListeners.toList()
        }
        for (cb in listeners) {
            cb(frame)
        }
    }

    private fun handleClosed() {
        val shouldNotify = lock.withLock {
            if (closedFlag) false else {
                closedFlag = true
                true
            }
        }
        if (!shouldNotify) return
        binSub.dispose()
        closeSub.dispose()
        errSub.dispose()
        notifyClosedListeners()
    }

    private fun notifyClosedListeners() {
        val closes = lock.withLock {
            closeListeners.toList().also {
                closeListeners.clear()
                frameListeners.clear()
                errorListeners.clear()
                bufferedFrames.clear()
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
