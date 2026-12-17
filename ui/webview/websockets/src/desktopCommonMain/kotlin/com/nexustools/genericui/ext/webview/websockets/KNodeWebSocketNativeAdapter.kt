package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.knode.websockets.client.WebSocketClient
import com.nexustools.knode.websockets.client.WebSocketClientOptions
import com.nexustools.knode.websockets.common.WsReadyState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * WebSocket client adapter backed by `knode:extensions:websockets:client` ([WebSocketClient])
 * with full subprotocol negotiation, extension/bufferedAmount inspection, binary/text frame
 * delivery, and dedicated [KNodeEventLoop] execution.
 */
class KNodeWebSocketNativeAdapter {
    private val lock = KNodePlatformLock()
    private val loopScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val eventLoop = KNodeEventLoop()

    private var activeClient: WebSocketClient? = null
    private var eventLoopJob: Job? = null
    private var pendingOpenSignal: CompletableDeferred<Boolean>? = null
    private var currentUrl: String? = null
    private var connectedState: Boolean = false
    private var disposedState: Boolean = false
    private var closeNotified: Boolean = false
    private var negotiatedProtocol: String = ""
    private var negotiatedExtensions: String = ""

    private var onOpenListener: (() -> Unit)? = null
    private var onTextMessageListener: ((String) -> Unit)? = null
    private var onBinaryMessageListener: ((ByteArray) -> Unit)? = null
    private var onErrorListener: ((Throwable) -> Unit)? = null
    private var onCloseListener: ((code: Int, reason: String) -> Unit)? = null

    val protocol: String
        get() = lock.withLock { activeClient?.protocol ?: negotiatedProtocol }

    val extensions: String
        get() = lock.withLock { activeClient?.extensions ?: negotiatedExtensions }

    val bufferedAmount: Long
        get() = lock.withLock { activeClient }?.bufferedAmount ?: 0L

    val isConnected: Boolean
        get() = lock.withLock {
            connectedState && !disposedState && activeClient?.readyState == WsReadyState.OPEN
        }

    val url: String?
        get() = lock.withLock { currentUrl }

    val isDisposed: Boolean
        get() = lock.withLock { disposedState }

    fun setOnOpen(listener: (() -> Unit)?) {
        lock.withLock { onOpenListener = listener }
    }

    fun setOnTextMessage(listener: ((String) -> Unit)?) {
        lock.withLock { onTextMessageListener = listener }
    }

    fun setOnBinaryMessage(listener: ((ByteArray) -> Unit)?) {
        lock.withLock { onBinaryMessageListener = listener }
    }

    fun setOnError(listener: ((Throwable) -> Unit)?) {
        lock.withLock { onErrorListener = listener }
    }

    fun setOnClose(listener: ((code: Int, reason: String) -> Unit)?) {
        lock.withLock { onCloseListener = listener }
    }

    suspend fun connect(
        url: String,
        protocols: List<String> = emptyList(),
        headers: Map<String, String> = emptyMap()
    ): Boolean {
        if (isDisposed) return false
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

        val (previousClient, previousJob) = lock.withLock {
            val prev = activeClient
            val prevJob = eventLoopJob
            activeClient = null
            eventLoopJob = null
            currentUrl = url
            connectedState = false
            closeNotified = false
            negotiatedProtocol = ""
            negotiatedExtensions = ""
            prev to prevJob
        }
        if (previousClient != null) {
            try {
                previousClient.terminate()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
            }
            eventLoop.stop(0)
            previousJob?.join()
        }

        val wsClient = WebSocketClient(
            WebSocketClientOptions(
                url = url,
                protocols = protocols,
                headers = headers,
                loop = eventLoop
            )
        )
        val openSignal = CompletableDeferred<Boolean>()

        wsClient.onOpen {
            val isCurrent = lock.withLock {
                if (activeClient !== wsClient) {
                    false
                } else {
                    connectedState = true
                    negotiatedProtocol = wsClient.protocol.orEmpty()
                    negotiatedExtensions = wsClient.extensions.orEmpty()
                    true
                }
            }
            if (!isCurrent) return@onOpen
            openSignal.complete(true)
            lock.withLock { onOpenListener }?.invoke()
        }

        wsClient.onMessage { msg ->
            if (lock.withLock { activeClient !== wsClient }) return@onMessage
            if (msg.isBinary) {
                lock.withLock { onBinaryMessageListener }?.invoke(msg.asByteArray())
            } else {
                lock.withLock { onTextMessageListener }?.invoke(msg.asText())
            }
        }

        wsClient.onError { err ->
            if (lock.withLock { activeClient !== wsClient }) return@onError
            openSignal.complete(false)
            lock.withLock { onErrorListener }?.invoke(err)
        }

        wsClient.onClose { code, reason, _ ->
            var isCurrent = false
            val shouldNotify = lock.withLock {
                if (activeClient !== wsClient) {
                    false
                } else {
                    isCurrent = true
                    activeClient = null
                    connectedState = false
                    if (closeNotified) {
                        false
                    } else {
                        closeNotified = true
                        true
                    }
                }
            }
            if (!isCurrent) return@onClose
            openSignal.complete(false)
            if (shouldNotify) {
                lock.withLock { onCloseListener }?.invoke(code, reason)
            }
            eventLoop.stop(0)
        }

        // Attach rejection handler before publishing activeClient so concurrent dispose()/terminate() never leaves an unhandled promise rejection.
        eventLoop.withCurrent {
            wsClient.connect().catchError {
                openSignal.complete(false)
                Unit
            }
        }
        val abortedByDispose = lock.withLock {
            if (disposedState) {
                true
            } else {
                activeClient = wsClient
                pendingOpenSignal = openSignal
                val runner = loopScope.launch {
                    eventLoop.run()
                }
                eventLoopJob = runner
                false
            }
        }
        if (abortedByDispose) {
            try {
                wsClient.terminate()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
            }
            openSignal.complete(false)
            eventLoop.stop(0)
            return false
        }

        return try {
            openSignal.await()
        } finally {
            lock.withLock {
                if (pendingOpenSignal === openSignal) {
                    pendingOpenSignal = null
                }
            }
        }
    }

    suspend fun sendText(text: String): Boolean {
        val client = lock.withLock {
            if (!connectedState || disposedState) null else activeClient
        } ?: return false
        val done = CompletableDeferred<Boolean>()
        eventLoop.nextTick {
            if (isDisposed || !client.isOpen) {
                done.complete(false)
                return@nextTick
            }
            client.send(text).then {
                done.complete(true)
            }.catchError { err ->
                lock.withLock { onErrorListener }?.invoke(err)
                done.complete(false)
            }
        }
        return done.await()
    }

    suspend fun sendBinary(bytes: ByteArray): Boolean {
        val client = lock.withLock {
            if (!connectedState || disposedState) null else activeClient
        } ?: return false
        val payload = bytes.copyOf()
        val done = CompletableDeferred<Boolean>()
        eventLoop.nextTick {
            if (isDisposed || !client.isOpen) {
                done.complete(false)
                return@nextTick
            }
            client.send(payload).then {
                done.complete(true)
            }.catchError { err ->
                lock.withLock { onErrorListener }?.invoke(err)
                done.complete(false)
            }
        }
        return done.await()
    }

    suspend fun close(code: Int, reason: String) {
        val (client, loopActive) = lock.withLock {
            connectedState = false
            val active = activeClient
            val running = !disposedState && !closeNotified && eventLoopJob?.isActive == true
            active to running
        }
        if (client == null || !loopActive || client.readyState == WsReadyState.CLOSED) return
        val done = CompletableDeferred<Unit>()
        eventLoop.nextTick {
            if (client.readyState == WsReadyState.CLOSED) {
                done.complete(Unit)
                return@nextTick
            }
            client.close(code, reason).then {
                done.complete(Unit)
            }.catchError { err ->
                lock.withLock { onErrorListener }?.invoke(err)
                done.complete(Unit)
            }
        }
        done.await()
    }

    fun dispose() {
        val cleanup = lock.withLock {
            if (disposedState) {
                null
            } else {
                disposedState = true
                val prev = activeClient
                activeClient = null
                val openSignal = pendingOpenSignal
                pendingOpenSignal = null
                val wasOpen = connectedState
                connectedState = false
                val notify = wasOpen && !closeNotified
                if (notify) closeNotified = true
                Triple(prev, notify, openSignal)
            }
        } ?: return
        val (clientToTerminate, shouldNotifyClose, signalToComplete) = cleanup
        signalToComplete?.complete(false)
        try {
            clientToTerminate?.terminate()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
        }
        eventLoop.stop(0)
        eventLoopJob?.cancel()
        eventLoopJob = null
        loopScope.cancel()
        if (shouldNotifyClose) {
            lock.withLock { onCloseListener }?.invoke(1000, "Disposed")
        }
    }
}
