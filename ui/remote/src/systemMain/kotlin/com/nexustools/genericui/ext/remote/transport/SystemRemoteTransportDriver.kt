package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeNetConnectOptions
import com.nexustools.knode.model.KNodeNetListenOptions
import com.nexustools.knode.model.KNodeNetServerOptions
import com.nexustools.knode.model.KNodeTlsConnectOptions
import com.nexustools.knode.modules.net.KNodeNet
import com.nexustools.knode.modules.net.KNodeNetModuleProvider
import com.nexustools.knode.modules.tls.KNodeTls
import com.nexustools.knode.modules.tls.KNodeTlsModuleProvider
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import com.nexustools.knode.websockets.client.WebSocketClient
import com.nexustools.knode.websockets.client.WebSocketClientOptions
import com.nexustools.knode.websockets.server.WebSocketServer
import com.nexustools.knode.websockets.server.WebSocketServerOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/**
 * Full-featured system transport driver supporting:
 * - TCP (`knode:modules:net`)
 * - TLS (`knode:modules:tls`)
 * - IPC named pipes / `AF_UNIX` / XPC (`knode:extensions:ipc`)
 * - WebSocket (`knode:extensions:websockets:client` / `:server`)
 * - In-memory duplex loopback
 */
object SystemRemoteTransportDriver : RemoteTransportDriver {

    private fun ensureProvidersRegistered() {
        if (KNodeModuleRegistry.getOrNull(KNodeModuleId.NET) == null) {
            KNodeModuleRegistry.registerProvider(KNodeNetModuleProvider)
        }
        if (KNodeModuleRegistry.getOrNull(KNodeModuleId.TLS) == null) {
            KNodeModuleRegistry.registerProvider(KNodeTlsModuleProvider)
        }
        IpcExtension.registerProviders()
    }

    override suspend fun connect(config: RemoteConnectConfig): RemoteTransportConnection {
        ensureProvidersRegistered()
        return when (config.transport) {
            RemoteTransportKind.IN_MEMORY ->
                InMemoryRemoteTransportRegistry.connect(config.inMemoryEndpointName)
            RemoteTransportKind.TCP -> connectTcp(config)
            RemoteTransportKind.TLS -> connectTls(config)
            RemoteTransportKind.IPC -> connectIpc(config)
            RemoteTransportKind.WEBSOCKET -> connectWebSocket(config)
        }
    }

    override suspend fun listen(config: RemoteServerConfig): RemoteTransportListener {
        ensureProvidersRegistered()
        return when (config.transport) {
            RemoteTransportKind.IN_MEMORY ->
                InMemoryRemoteTransportRegistry.bind(config.inMemoryEndpointName)
            RemoteTransportKind.TCP -> listenTcp(config)
            RemoteTransportKind.TLS -> listenTls(config)
            RemoteTransportKind.IPC -> listenIpc(config)
            RemoteTransportKind.WEBSOCKET -> listenWebSocket(config)
        }
    }

    private suspend fun connectTcp(config: RemoteConnectConfig): RemoteTransportConnection {
        val loop = KNodeEventLoop.current()
        var connected = false
        var failed: Throwable? = null
        val signal = CompletableDeferred<Unit>()
        val socket = KNodeNet.connect(
            KNodeNetConnectOptions(
                port = config.port,
                host = config.host.ifBlank { "127.0.0.1" },
                noDelay = true,
                timeoutMs = config.connectTimeoutMs
            )
        )
        val connectSub = socket.onConnect {
            connected = true
            signal.complete(Unit)
        }
        val errorSub = socket.onError { err ->
            if (!connected && failed == null) failed = err
            signal.complete(Unit)
        }
        val closeSub = socket.onClose {
            signal.complete(Unit)
        }
        awaitEventSignal(loop, config.connectTimeoutMs, signal, connectSub, errorSub, closeSub)
        failed?.let {
            socket.destroy()
            throw it
        }
        if (!connected) {
            socket.destroy()
            throw IllegalStateException("TCP connection to ${config.host}:${config.port} did not complete.")
        }
        return NetSocketRemoteTransportConnection(socket, "tcp://${config.host}:${config.port}")
    }

    private suspend fun connectTls(config: RemoteConnectConfig): RemoteTransportConnection {
        val loop = KNodeEventLoop.current()
        var connected = false
        var failed: Throwable? = null
        val signal = CompletableDeferred<Unit>()
        val caList = config.tlsCaPem?.takeIf { it.isNotBlank() }?.let {
            listOf(KNodeBuffer.from(it, KNodeBufferEncoding.UTF8))
        } ?: emptyList()
        val socket = KNodeTls.connect(
            KNodeTlsConnectOptions(
                port = config.port,
                host = config.host.ifBlank { "127.0.0.1" },
                servername = config.tlsServerName ?: config.host,
                ca = caList,
                rejectUnauthorized = config.tlsRejectUnauthorized,
                timeoutMs = config.connectTimeoutMs
            )
        )
        val connectSub = socket.onSecureConnect {
            connected = true
            signal.complete(Unit)
        }
        val errorSub = socket.onError { err ->
            if (!connected && failed == null) failed = err
            signal.complete(Unit)
        }
        val closeSub = socket.onClose {
            signal.complete(Unit)
        }
        awaitEventSignal(loop, config.connectTimeoutMs, signal, connectSub, errorSub, closeSub)
        failed?.let {
            socket.destroy()
            throw it
        }
        if (!connected) {
            socket.destroy()
            throw IllegalStateException("TLS connection to ${config.host}:${config.port} did not complete.")
        }
        return NetSocketRemoteTransportConnection(socket, "tls://${config.host}:${config.port}")
    }

    private suspend fun connectIpc(config: RemoteConnectConfig): RemoteTransportConnection {
        val addr = if (config.ipcEndpointAddress.isNotBlank()) {
            val resolved = IpcChannelAddress.resolveDesktopEndpoint(config.ipcChannelName)
            resolved.copy(endpointAddress = config.ipcEndpointAddress)
        } else {
            IpcChannelAddress.resolveDesktopEndpoint(config.ipcChannelName)
        }
        val conn = IpcClient.connectAsync(addr, timeoutMs = config.connectTimeoutMs.toInt().coerceAtLeast(500))
            ?: throw IllegalStateException("Failed to connect IPC channel '${addr.endpointAddress}'.")
        return IpcRemoteTransportConnection(conn, "ipc://${addr.endpointAddress}")
    }

    private suspend fun connectWebSocket(config: RemoteConnectConfig): RemoteTransportConnection {
        val targetUrl = config.wsUrl.trim().ifEmpty {
            "ws://${config.host}:${config.port}/remote"
        }
        val tlsOpts = if (targetUrl.startsWith("wss://", ignoreCase = true)) {
            KNodeTlsConnectOptions(
                port = config.port,
                host = config.host,
                servername = config.tlsServerName ?: config.host,
                rejectUnauthorized = config.tlsRejectUnauthorized
            )
        } else {
            null
        }
        val ws = WebSocketClient(
            WebSocketClientOptions(
                url = targetUrl,
                protocols = listOf("genericui-remote"),
                handshakeTimeoutMs = config.connectTimeoutMs,
                tlsOptions = tlsOpts
            )
        )
        ws.connectAwait()
        return WebSocketClientRemoteTransportConnection(ws, targetUrl)
    }

    private suspend fun listenTcp(config: RemoteServerConfig): RemoteTransportListener {
        val loop = KNodeEventLoop.current()
        var listening = false
        var failed: Throwable? = null
        val signal = CompletableDeferred<Unit>()
        val server = KNodeNet.createServer(KNodeNetServerOptions(noDelay = true))
        val listener = NetServerRemoteTransportListener(server, scheme = "tcp")
        val listenSub = server.onListening {
            listening = true
            signal.complete(Unit)
        }
        val errorSub = server.onError { err ->
            if (!listening && failed == null) failed = err
            signal.complete(Unit)
        }
        val closeSub = server.onClose {
            signal.complete(Unit)
        }
        server.listen(
            KNodeNetListenOptions(
                port = config.port,
                host = config.host.ifBlank { "127.0.0.1" }
            )
        )
        awaitEventSignal(loop, 5_000L, signal, listenSub, errorSub, closeSub)
        failed?.let {
            listener.close()
            throw it
        }
        return listener
    }

    private suspend fun listenTls(config: RemoteServerConfig): RemoteTransportListener {
        val loop = KNodeEventLoop.current()
        var listening = false
        var failed: Throwable? = null
        val signal = CompletableDeferred<Unit>()
        val certBuf = config.tlsCertPem?.let { KNodeBuffer.from(it, KNodeBufferEncoding.UTF8) }
        val keyBuf = config.tlsKeyPem?.let { KNodeBuffer.from(it, KNodeBufferEncoding.UTF8) }
        val caList = config.tlsCaPem?.let { listOf(KNodeBuffer.from(it, KNodeBufferEncoding.UTF8)) } ?: emptyList()
        val tlsServer = KNodeTls.createServer(
            com.nexustools.knode.model.KNodeTlsOptions(
                key = keyBuf,
                cert = certBuf,
                ca = caList
            )
        )
        val listener = NetServerRemoteTransportListener(tlsServer, scheme = "tls")
        val listenSub = tlsServer.onListening {
            listening = true
            signal.complete(Unit)
        }
        val errorSub = tlsServer.onError { err ->
            if (!listening && failed == null) failed = err
            signal.complete(Unit)
        }
        val closeSub = tlsServer.onClose {
            signal.complete(Unit)
        }
        tlsServer.listen(
            KNodeNetListenOptions(
                port = config.port,
                host = config.host.ifBlank { "127.0.0.1" }
            )
        )
        awaitEventSignal(loop, 5_000L, signal, listenSub, errorSub, closeSub)
        failed?.let {
            listener.close()
            throw it
        }
        return listener
    }

    private suspend fun listenIpc(config: RemoteServerConfig): RemoteTransportListener {
        val ipcServer = IpcServer()
        var listenerRef: IpcServerRemoteTransportListener? = null
        val boundAddr = ipcServer.bindAsync(channelName = config.ipcChannelName) { conn ->
            listenerRef?.onRawIpcConnected(conn)
        }
        return IpcServerRemoteTransportListener(ipcServer, boundAddr).also {
            listenerRef = it
        }
    }

    private suspend fun listenWebSocket(config: RemoteServerConfig): RemoteTransportListener {
        val tlsOpts = if (config.tlsCertPem != null && config.tlsKeyPem != null) {
            com.nexustools.knode.model.KNodeTlsOptions(
                cert = KNodeBuffer.from(config.tlsCertPem, KNodeBufferEncoding.UTF8),
                key = KNodeBuffer.from(config.tlsKeyPem, KNodeBufferEncoding.UTF8)
            )
        } else {
            null
        }
        val wsServer = WebSocketServer(
            WebSocketServerOptions(
                host = config.host.ifBlank { "127.0.0.1" },
                port = config.port,
                path = config.wsPath.ifBlank { "/remote" },
                tlsOptions = tlsOpts
            )
        )
        val actualPort = wsServer.listenAwait(config.port, config.host.ifBlank { "127.0.0.1" })
        val scheme = if (tlsOpts != null) "wss" else "ws"
        return WebSocketServerRemoteTransportListener(wsServer, actualPort, scheme)
    }

    private suspend fun awaitEventSignal(
        loop: KNodeEventLoop,
        timeoutMs: Long,
        signal: CompletableDeferred<Unit>,
        vararg disposables: KNodeDisposable
    ) {
        val normalizedTimeoutMs = timeoutMs.coerceAtLeast(200L)
        try {
            if (loop.isRunning) {
                withTimeoutOrNull(normalizedTimeoutMs) {
                    signal.await()
                }
                return
            }
            val startMark = TimeSource.Monotonic.markNow()
            while (!signal.isCompleted) {
                val remainingMs = normalizedTimeoutMs - startMark.elapsedNow().inWholeMilliseconds
                if (remainingMs <= 0L) break
                if (!loop.runOnce()) {
                    val nextDelayMs = loop.nextTimerDelayMs()
                    if (nextDelayMs == null && loop.isAutoPumpEnabled) {
                        withTimeoutOrNull(remainingMs) {
                            signal.await()
                        }
                    } else {
                        val waitMs = (nextDelayMs?.coerceIn(1L, 50L) ?: 50L).coerceAtMost(remainingMs)
                        withTimeoutOrNull(waitMs) {
                            signal.await()
                        }
                    }
                }
            }
        } finally {
            for (d in disposables) {
                d.dispose()
            }
        }
    }
}
