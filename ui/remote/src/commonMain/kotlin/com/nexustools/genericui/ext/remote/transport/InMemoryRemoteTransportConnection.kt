package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.io.KNodeDisposable

/**
 * One endpoint of an [InMemoryRemoteTransportPair] passing encoded/decoded [RemoteProtocolFrame]s
 * through [RemoteFrameCodec] so tests and embedded loopback exercise the real binary protocol.
 */
class InMemoryRemoteTransportConnection internal constructor(
    override val transportDescription: String
) : RemoteTransportConnection {

    private val lock = PlatformReentrantLock()
    internal var peer: InMemoryRemoteTransportConnection? = null
    private var openFlag: Boolean = true
    private var disposedFlag: Boolean = false
    private val frameListeners = mutableListOf<(RemoteProtocolFrame) -> Unit>()
    private val closeListeners = mutableListOf<() -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val bufferedFrames = ArrayDeque<RemoteProtocolFrame>()

    override val isOpen: Boolean
        get() = lock.withLock { openFlag && !disposedFlag }

    override val isDisposed: Boolean
        get() = lock.withLock { disposedFlag }

    override fun sendFrame(frame: RemoteProtocolFrame) {
        val target = lock.withLock {
            if (!openFlag || disposedFlag) return
            peer
        } ?: return
        // Round-trip through RemoteFrameCodec to guarantee exact binary fidelity in loopback.
        val wireBytes = RemoteFrameCodec.encodeLengthPrefixed(frame)
        val decoded = RemoteFrameCodec.decodeLengthPrefixedSingle(wireBytes)
        target.deliverFrame(decoded)
    }

    internal fun deliverFrame(frame: RemoteProtocolFrame) {
        val snapshot = lock.withLock {
            if (!openFlag || disposedFlag) return
            if (frameListeners.isEmpty()) {
                bufferedFrames.addLast(frame)
                return
            }
            frameListeners.toList()
        }
        for (listener in snapshot) {
            listener(frame)
        }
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
        if (alreadyClosed) {
            listener()
        }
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
        val (peerToNotify, closes) = lock.withLock {
            if (disposedFlag) return
            openFlag = false
            disposedFlag = true
            val p = peer
            peer = null
            val c = closeListeners.toList()
            closeListeners.clear()
            frameListeners.clear()
            errorListeners.clear()
            bufferedFrames.clear()
            p to c
        }
        for (cb in closes) {
            cb()
        }
        peerToNotify?.closeFromPeer()
    }

    private fun closeFromPeer() {
        val closes = lock.withLock {
            if (disposedFlag) return
            openFlag = false
            disposedFlag = true
            peer = null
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
}
