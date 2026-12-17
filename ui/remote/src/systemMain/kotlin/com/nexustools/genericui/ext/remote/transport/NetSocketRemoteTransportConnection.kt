package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteFrameAccumulator
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.api.KNodeNetSocket
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.io.KNodeDisposable
import kotlinx.coroutines.CancellationException

/**
 * [RemoteTransportConnection] over a `knode:modules:net` [KNodeNetSocket] or `knode:modules:tls`
 * [com.nexustools.knode.api.KNodeTlsSocket] using length-prefixed [RemoteFrameCodec] framing.
 */
class NetSocketRemoteTransportConnection(
    private val socket: KNodeNetSocket,
    override val transportDescription: String
) : RemoteTransportConnection {

    private val lock = PlatformReentrantLock()
    private val accumulator = RemoteFrameAccumulator()
    private var openFlag: Boolean = !socket.destroyed
    private var disposedFlag: Boolean = false
    private val frameListeners = mutableListOf<(RemoteProtocolFrame) -> Unit>()
    private val closeListeners = mutableListOf<() -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val bufferedFrames = ArrayDeque<RemoteProtocolFrame>()

    private val dataSub: KNodeDisposable
    private val endSub: KNodeDisposable
    private val closeSub: KNodeDisposable
    private val errorSub: KNodeDisposable

    init {
        socket.setNoDelay(true)
        dataSub = socket.onData { buf ->
            val chunk = buf.toByteArray()
            if (chunk.isEmpty()) return@onData
            try {
                val decoded = lock.withLock { accumulator.feed(chunk) }
                for (frame in decoded) {
                    deliverFrame(frame)
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                dispatchError(t)
                close()
            }
        }
        endSub = socket.onEnd {
            handleClosed()
        }
        closeSub = socket.onClose {
            handleClosed()
        }
        errorSub = socket.onError { err ->
            dispatchError(err)
            handleClosed()
        }
    }

    override val isOpen: Boolean
        get() = lock.withLock { openFlag && !disposedFlag && !socket.destroyed }

    override val isDisposed: Boolean
        get() = lock.withLock { disposedFlag }

    override fun sendFrame(frame: RemoteProtocolFrame) {
        if (!isOpen) return
        val wire = RemoteFrameCodec.encodeLengthPrefixed(frame)
        socket.write(KNodeBuffer.wrap(wire))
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
            if (!openFlag || disposedFlag) true else {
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
        val shouldDestroy = lock.withLock {
            if (disposedFlag) false else {
                openFlag = false
                disposedFlag = true
                true
            }
        }
        if (!shouldDestroy) return
        dataSub.dispose()
        endSub.dispose()
        closeSub.dispose()
        errorSub.dispose()
        socket.destroy()
        notifyClosedListeners()
    }

    private fun deliverFrame(frame: RemoteProtocolFrame) {
        val listeners = lock.withLock {
            if (disposedFlag || !openFlag) return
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
            if (!openFlag && disposedFlag) false else {
                openFlag = false
                disposedFlag = true
                true
            }
        }
        if (!shouldNotify) return
        dataSub.dispose()
        endSub.dispose()
        closeSub.dispose()
        errorSub.dispose()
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
