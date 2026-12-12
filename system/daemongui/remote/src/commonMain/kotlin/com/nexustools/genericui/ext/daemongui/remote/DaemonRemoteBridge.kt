package com.nexustools.genericui.ext.daemongui.remote

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.daemongui.DaemonCursesSession
import com.nexustools.genericui.ext.daemongui.DaemonDashboardFragment
import com.nexustools.genericui.ext.daemongui.DaemonLogViewerFragment
import com.nexustools.genericui.ext.daemongui.DaemonSettingsFragment
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnector
import com.nexustools.genericui.ext.remote.transport.RemoteTransportListener
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Projects [DaemonDashboardFragment], [DaemonSettingsFragment], and [DaemonLogViewerFragment]
 * over `:extensions:ui:remote` transports (`TCP`, `TLS`, `IPC`, `WEBSOCKET`, `IN_MEMORY`).
 *
 * Uses [RemoteTransportConnector], [RemoteServerConfig], [RemoteConnectConfig], and
 * [DaemonCursesSession] to bind a remote-capable management endpoint and track connected clients.
 */
class DaemonRemoteBridge(
    val supervisor: DaemonSupervisor,
    val ipcBridge: DaemonIpcBridge? = null,
    private val sessionFactory: () -> DaemonCursesSession = {
        DaemonCursesSession(supervisor = supervisor, ipcBridge = ipcBridge)
    }
) : Disposable {

    private val lock = KNodePlatformLock()
    private val activeConnections = mutableListOf<RemoteTransportConnection>()
    private val disposables = mutableListOf<KNodeDisposable>()

    private var listener: RemoteTransportListener? = null
    private var managedSession: DaemonCursesSession? = null

    var activeServerConfig: RemoteServerConfig? = null
        private set

    var activeConnectConfig: RemoteConnectConfig? = null
        private set

    override var isDisposed: Boolean = false
        private set

    val supportedTransports: List<RemoteTransportKind>
        get() = RemoteTransportKind.entries

    val isListening: Boolean
        get() = listener?.isListening == true

    val boundPort: Int
        get() = listener?.boundPort ?: 0

    val boundAddress: String
        get() = listener?.boundAddress.orEmpty()

    val activeConnectionCount: Int
        get() = lock.withLock { activeConnections.size }

    var onClientConnected: ((RemoteTransportConnection) -> Unit)? = null
    var onClientDisconnected: ((RemoteTransportConnection) -> Unit)? = null
    var onError: ((Throwable) -> Unit)? = null

    fun ensureSession(): DaemonCursesSession = lock.withLock {
        managedSession ?: sessionFactory().also { managedSession = it }
    }

    fun buildServerConfig(
        transport: RemoteTransportKind = RemoteTransportKind.IPC,
        host: String = "127.0.0.1",
        port: Int = 0,
        ipcChannelName: String = defaultChannelName(),
        wsPath: String = "/remote",
        inMemoryEndpointName: String = defaultInMemoryEndpointName(),
        tlsCertPem: String? = null,
        tlsKeyPem: String? = null,
        tlsCaPem: String? = null,
        requireToken: String? = null,
        serverName: String = supervisor.currentSpec?.displayName?.ifBlank { "DaemonGui Remote" } ?: "DaemonGui Remote"
    ): RemoteServerConfig = RemoteServerConfig(
        transport = transport,
        host = host,
        port = port,
        ipcChannelName = ipcChannelName,
        wsPath = wsPath,
        inMemoryEndpointName = inMemoryEndpointName,
        tlsCertPem = tlsCertPem,
        tlsKeyPem = tlsKeyPem,
        tlsCaPem = tlsCaPem,
        requireToken = requireToken,
        serverName = serverName
    )

    fun buildConnectConfig(
        transport: RemoteTransportKind = activeServerConfig?.transport ?: RemoteTransportKind.IPC,
        host: String = activeServerConfig?.host ?: "127.0.0.1",
        port: Int = boundPort.takeIf { it > 0 } ?: (activeServerConfig?.port ?: transport.defaultPort),
        ipcChannelName: String = activeServerConfig?.ipcChannelName ?: defaultChannelName(),
        ipcEndpointAddress: String = boundAddress,
        wsUrl: String = "ws://$host:$port${activeServerConfig?.wsPath ?: "/remote"}",
        inMemoryEndpointName: String = activeServerConfig?.inMemoryEndpointName ?: defaultInMemoryEndpointName(),
        sessionToken: String = activeServerConfig?.requireToken.orEmpty(),
        clientName: String = "DaemonGui Client"
    ): RemoteConnectConfig = RemoteConnectConfig(
        transport = transport,
        host = host,
        port = port,
        ipcChannelName = ipcChannelName,
        ipcEndpointAddress = ipcEndpointAddress,
        wsUrl = wsUrl,
        inMemoryEndpointName = inMemoryEndpointName,
        sessionToken = sessionToken,
        clientName = clientName
    )

    suspend fun start(config: RemoteServerConfig = buildServerConfig()): Boolean {
        if (isDisposed) return false
        stop()
        ensureSession()
        val transportListener = RemoteTransportConnector.listen(config)
        val connHandle = transportListener.onConnection { conn ->
            lock.withLock {
                activeConnections += conn
            }
            conn.onClose {
                lock.withLock {
                    activeConnections.remove(conn)
                }
                onClientDisconnected?.invoke(conn)
            }
            onClientConnected?.invoke(conn)
        }
        val errHandle = transportListener.onError { err ->
            supervisor.appendLog(
                level = DaemonLogLevel.WARN,
                message = "Remote UI bridge error: ${err.message ?: err}",
                source = "remote"
            )
            onError?.invoke(err)
        }
        lock.withLock {
            listener = transportListener
            activeServerConfig = config
            activeConnectConfig = buildConnectConfig(
                transport = config.transport,
                host = config.host,
                port = transportListener.boundPort.takeIf { it > 0 } ?: config.port,
                ipcChannelName = config.ipcChannelName,
                ipcEndpointAddress = transportListener.boundAddress,
                inMemoryEndpointName = config.inMemoryEndpointName,
                sessionToken = config.requireToken.orEmpty()
            )
            disposables += connHandle
            disposables += errHandle
        }
        return transportListener.isListening
    }

    suspend fun startFromConnectConfig(config: RemoteConnectConfig): Boolean {
        val serverConfig = RemoteServerConfig(
            transport = config.transport,
            host = config.host,
            port = config.port,
            ipcChannelName = config.ipcChannelName,
            inMemoryEndpointName = config.inMemoryEndpointName,
            tlsCaPem = config.tlsCaPem,
            requireToken = config.sessionToken.takeIf { it.isNotBlank() },
            serverName = supervisor.currentSpec?.displayName?.ifBlank { "DaemonGui Remote" } ?: "DaemonGui Remote"
        )
        return start(serverConfig)
    }

    fun openDashboard() {
        ensureSession().openDashboard()
    }

    fun openSettings() {
        ensureSession().openSettings()
    }

    fun openLogs() {
        ensureSession().openLogs()
    }

    fun activeRoute(): String? = managedSession?.activeRoute

    fun stop() {
        val toDispose = mutableListOf<KNodeDisposable>()
        val connsToClose = mutableListOf<RemoteTransportConnection>()
        var currentListener: RemoteTransportListener? = null
        lock.withLock {
            toDispose.addAll(disposables)
            disposables.clear()
            connsToClose.addAll(activeConnections)
            activeConnections.clear()
            currentListener = listener
            listener = null
        }
        for (d in toDispose) {
            d.dispose()
        }
        for (conn in connsToClose) {
            conn.close()
        }
        currentListener?.close()
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        stop()
        managedSession?.dispose()
        managedSession = null
    }

    private fun defaultChannelName(): String {
        val base = supervisor.currentSpec?.ipcEndpoint?.takeIf { it.isNotBlank() }
            ?: supervisor.currentSpec?.daemonId?.takeIf { it.isNotBlank() }
            ?: "daemongui"
        return "$base-remote"
    }

    private fun defaultInMemoryEndpointName(): String {
        val base = supervisor.currentSpec?.daemonId?.takeIf { it.isNotBlank() } ?: "daemongui"
        return "$base-remote-loopback"
    }
}
