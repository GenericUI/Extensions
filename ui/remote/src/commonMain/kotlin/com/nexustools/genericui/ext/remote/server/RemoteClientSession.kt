@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.remote.server

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.peer.RemoteWindowNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteExtensionCommandMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteGoodbyeMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong

/**
 * Active server-side remote UI session owning a client's [RemoteNativeFactory], hosted root
 * [Fragment], and bidirectional protocol message dispatching.
 */
class RemoteClientSession(
    override val sessionId: String,
    val connection: RemoteTransportConnection,
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot,
    private val fragmentFactory: (RemoteClientSession) -> Fragment
) : RemoteServerSessionBridge {

    val remoteFactory: RemoteNativeFactory = RemoteNativeFactory(this)
    private val idCounter = AtomicInt(1)
    private val sendSequence = AtomicLong(1L)
    private val lock = PlatformReentrantLock()
    private val eventListeners = linkedMapOf<String, (RemoteEventMessage) -> Unit>()

    private var hostWindow: Window? = null
    private var hostFragment: FragmentHostFragment? = null
    private var contentFragment: Fragment? = null
    private var started: Boolean = false
    private var closed: Boolean = false

    val hostedFragment: Fragment?
        get() = contentFragment

    val hostedWindow: Window?
        get() = hostWindow

    fun start() {
        val shouldStart = lock.withLock {
            if (started || closed) false else {
                started = true
                true
            }
        }
        if (!shouldStart) return

        RemoteComponentRegistry.notifyServerSessionStarted(this)
        val frag = fragmentFactory(this)
        val initialTitle = frag.pageTitle.ifBlank { "GenericUI Remote" }
        val win = Window(
            title = initialTitle,
            initialSize = Size(
                width = clientCapabilities.viewportWidth.coerceAtLeast(320),
                height = clientCapabilities.viewportHeight.coerceAtLeast(240)
            )
        )
        val host = FragmentHostFragment()
        win.setFragment(host)
        win.show(remoteFactory)
        host.setRootFragment(frag)
        if (frag.pageTitle.isNotBlank()) {
            win.setTitle(frag.pageTitle)
        }
        (win.nativeImpl as? RemoteWindowNativeImpl)?.emitChromeSync()

        lock.withLock {
            contentFragment = frag
            hostFragment = host
            hostWindow = win
        }
    }

    override fun allocateComponentId(prefix: String): String {
        val next = idCounter.fetchAndAdd(1)
        return "${prefix}_$next"
    }

    override fun send(message: RemoteMessage) {
        if (closed || !connection.isOpen) return
        val seq = sendSequence.fetchAndAdd(1L)
        val frame = RemoteMessageCodec.encodeToFrame(message, seq)
        connection.sendFrame(frame)
    }

    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {
        lock.withLock {
            eventListeners[componentId] = listener
        }
    }

    override fun unregisterEventListener(componentId: String) {
        lock.withLock {
            eventListeners.remove(componentId)
        }
    }

    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {
        send(
            RemoteCreateComponentMessage(
                componentId = componentId,
                kind = kind,
                classPrefix = classPrefix,
                htmlTag = htmlTag,
                extensionKey = extensionKey,
                initProps = initProps
            )
        )
    }

    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        send(
            RemoteExtensionCommandMessage(
                extensionKey = extensionKey,
                componentId = componentId,
                commandPayload = payload
            )
        )
    }

    internal fun handleClientMessage(message: RemoteMessage) {
        if (closed) return
        when (message) {
            is RemoteEventMessage -> {
                val listener = lock.withLock { eventListeners[message.componentId] }
                listener?.invoke(message)
            }
            is RemoteExtensionCommandMessage -> {
                RemoteComponentRegistry.dispatchServerCommand(
                    extensionKey = message.extensionKey,
                    componentId = message.componentId,
                    payload = message.commandPayload,
                    session = this
                )
            }
            is RemoteGoodbyeMessage -> close(sendGoodbye = false, reason = message.reason)
            else -> Unit
        }
    }

    fun close(sendGoodbye: Boolean = true, reason: String = "session_closed") {
        val winToClose = lock.withLock {
            if (closed) return
            closed = true
            val w = hostWindow
            hostWindow = null
            hostFragment = null
            contentFragment = null
            eventListeners.clear()
            w
        }
        if (sendGoodbye && connection.isOpen) {
            try {
                send(RemoteGoodbyeMessage(reason = reason, clean = true))
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
            }
        }
        try {
            winToClose?.close()
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
        }
        try {
            connection.close()
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
        }
        RemoteComponentRegistry.notifyServerSessionClosed(this)
    }
}
