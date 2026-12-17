@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.remote.server

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.ext.remote.protocol.RemoteCapabilitiesMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloAckMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnector
import com.nexustools.genericui.ext.remote.transport.RemoteTransportListener
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong

/**
 * Multi-transport GenericUI Remote UI server accepting connections over TCP, TLS, IPC,
 * WebSocket, or in-memory duplex endpoints and spawning a [RemoteClientSession] per client.
 */
class RemoteUiServer(
    val config: RemoteServerConfig,
    private val sessionFactory: (RemoteClientSession) -> Fragment
) {
    private val lock = PlatformReentrantLock()
    private val sessionCounter = AtomicInt(1)
    private val sessions = linkedMapOf<String, RemoteClientSession>()
    private var listener: RemoteTransportListener? = null
    private var started: Boolean = false
    private var closed: Boolean = false

    var onClientConnected: ((RemoteClientSession) -> Unit)? = null
    var onClientDisconnected: ((RemoteClientSession) -> Unit)? = null
    var onError: ((Throwable) -> Unit)? = null

    val isListening: Boolean
        get() = listener?.isListening == true

    val boundPort: Int
        get() = listener?.boundPort ?: config.port

    val boundAddress: String
        get() = listener?.boundAddress ?: config.host

    suspend fun start(): RemoteUiServer {
        if (started && listener != null) return this
        val boundListener = RemoteTransportConnector.listen(config)
        boundListener.onError { err -> onError?.invoke(err) }
        boundListener.onConnection { conn -> acceptConnection(conn) }
        lock.withLock {
            listener = boundListener
            started = true
            closed = false
        }
        return this
    }

    fun activeSessions(): List<RemoteClientSession> = lock.withLock { sessions.values.toList() }

    private fun acceptConnection(connection: RemoteTransportConnection) {
        val sendSeq = AtomicLong(1L)
        var accepted = false
        var activeSession: RemoteClientSession? = null
        val assignedSessionId = "sess_${sessionCounter.fetchAndAdd(1)}"

        connection.onFrame { frame ->
            val msg = try {
                RemoteMessageCodec.decodeFromFrame(frame)
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
                onError?.invoke(err)
                return@onFrame
            }
            val currentSession = activeSession
            if (currentSession != null) {
                currentSession.handleClientMessage(msg)
                return@onFrame
            }

            when (msg) {
                is RemoteHelloMessage -> {
                    val required = config.requireToken
                    val tokenOk = required.isNullOrEmpty() || required == msg.sessionToken
                    val versionOk = msg.protocolVersion == RemoteProtocolFrame.CURRENT_VERSION.toInt()
                    val ok = tokenOk && versionOk
                    val rejection = when {
                        !versionOk -> "Unsupported protocol version: ${msg.protocolVersion}"
                        !tokenOk -> "Invalid session token"
                        else -> null
                    }
                    accepted = ok
                    val ack = RemoteHelloAckMessage(
                        accepted = ok,
                        protocolVersion = RemoteProtocolFrame.CURRENT_VERSION.toInt(),
                        serverName = config.serverName,
                        sessionId = assignedSessionId,
                        rejectionReason = rejection
                    )
                    connection.sendFrame(RemoteMessageCodec.encodeToFrame(ack, sendSeq.fetchAndAdd(1L)))
                    if (!ok) {
                        connection.close()
                    }
                }
                is RemoteCapabilitiesMessage -> {
                    if (!accepted) {
                        connection.close()
                        return@onFrame
                    }
                    val session = RemoteClientSession(
                        sessionId = assignedSessionId,
                        connection = connection,
                        clientCapabilities = msg.snapshot,
                        fragmentFactory = sessionFactory
                    )
                    activeSession = session
                    lock.withLock {
                        sessions[assignedSessionId] = session
                    }
                    session.start()
                    onClientConnected?.invoke(session)
                }
                else -> Unit
            }
        }

        connection.onClose {
            val removed = lock.withLock { sessions.remove(assignedSessionId) }
            if (removed != null) {
                removed.close(sendGoodbye = false, reason = "transport_closed")
                onClientDisconnected?.invoke(removed)
            }
        }

        connection.onError { err ->
            onError?.invoke(err)
        }
    }

    fun close() {
        val (toClose, activeListener) = lock.withLock {
            if (closed) return
            closed = true
            val sessionsCopy = sessions.values.toList()
            sessions.clear()
            val listenerCopy = listener
            listener = null
            sessionsCopy to listenerCopy
        }
        for (sess in toClose) {
            sess.close(sendGoodbye = true, reason = "server_shutdown")
        }
        try {
            activeListener?.close()
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
            onError?.invoke(err)
        }
    }
}
