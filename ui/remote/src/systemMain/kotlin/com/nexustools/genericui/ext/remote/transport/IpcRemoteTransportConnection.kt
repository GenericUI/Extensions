package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.ipc.IpcConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * [RemoteTransportConnection] over `knode:extensions:ipc` ([IpcConnection]) supporting
 * Windows Named Pipes, POSIX/JVM `AF_UNIX` domain sockets, and macOS XPC Mach channels.
 */
class IpcRemoteTransportConnection(
    private val ipcConnection: IpcConnection,
    override val transportDescription: String
) : RemoteTransportConnection {

    private val lock = PlatformReentrantLock()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var openFlag: Boolean = !ipcConnection.isClosed
    private var disposedFlag: Boolean = false
    private val frameListeners = mutableListOf<(RemoteProtocolFrame) -> Unit>()
    private val closeListeners = mutableListOf<() -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()
    private val bufferedFrames = ArrayDeque<RemoteProtocolFrame>()

    private val closeSub: KNodeDisposable
    private val errSub: KNodeDisposable

    init {
        closeSub = ipcConnection.onClose {
            handleClosed()
        }
        errSub = ipcConnection.onError { err ->
            dispatchError(err)
            handleClosed()
        }
        ioScope.launch {
            while (isOpen) {
                val body = try {
                    ipcConnection.readBodyAsync(100)
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    if (isOpen) {
                        dispatchError(t)
                        handleClosed()
                    }
                    break
                }
                if (body == null) {
                    if (ipcConnection.isClosed) {
                        handleClosed()
                        break
                    }
                    continue
                }
                if (body.isNotEmpty()) {
                    try {
                        val frame = RemoteFrameCodec.decodeFrameBody(body)
                        deliverFrame(frame)
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                        dispatchError(t)
                    }
                }
            }
        }
    }

    override val isOpen: Boolean
        get() = lock.withLock { openFlag && !disposedFlag && !ipcConnection.isClosed }

    override val isDisposed: Boolean
        get() = lock.withLock { disposedFlag }

    override fun sendFrame(frame: RemoteProtocolFrame) {
        if (!isOpen) return
        val body = RemoteFrameCodec.encodeFrameBody(frame)
        ipcConnection.sendBody(body)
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
        val shouldClose = lock.withLock {
            if (disposedFlag) false else {
                openFlag = false
                disposedFlag = true
                true
            }
        }
        if (!shouldClose) return
        closeSub.dispose()
        errSub.dispose()
        ioScope.cancel()
        ipcConnection.close()
        notifyClosedListeners()
    }

    private fun deliverFrame(frame: RemoteProtocolFrame) {
        val listeners = lock.withLock {
            if (!openFlag || disposedFlag) return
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
        closeSub.dispose()
        errSub.dispose()
        ioScope.cancel()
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
