@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.remote.client

import com.nexustools.genericui.component.navigation.BottomNavigationBar
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.ext.remote.peer.RemoteApplicationNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteCapabilitiesMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteExtensionCommandMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteGoodbyeMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloAckMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTitleBarSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdatePropsMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteWindowChromeMessage
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnector
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.genericui.window.TitleBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.atomics.AtomicLong

/**
 * Client-side GenericUI Remote UI session maintaining the live native component mirror map,
 * applying server chrome/tree/style updates onto an attached [RemoteFragment], and streaming
 * client events back to the server.
 */
class RemoteUiClient(
    val config: RemoteConnectConfig,
    val capabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot.capture()
) : RemoteClientSessionBridge {

    private val lock = PlatformReentrantLock()
    private val sendSequence = AtomicLong(1L)
    private val componentMap = linkedMapOf<String, AbstractComponent>()

    private var connection: RemoteTransportConnection? = null
    private var helloAckDeferred: CompletableDeferred<RemoteHelloAckMessage>? = null
    private var attachedFragment: RemoteFragment? = null
    private var rootComponent: AbstractComponent? = null
    private var latestChrome: RemoteWindowChromeMessage? = null
    private var disconnected: Boolean = false
    private val appliedStyleSheets = linkedMapOf<String, String>()
    private var remoteThemeMode: ThemeMode? = null
    private var remoteThemeColorHex: String? = null

    var sessionId: String = ""
        private set

    var serverName: String = ""
        private set

    var onDisconnected: ((String?) -> Unit)? = null
    var onError: ((Throwable) -> Unit)? = null

    val isConnected: Boolean
        get() = connection?.isOpen == true && !disconnected

    val activeRootComponent: AbstractComponent?
        get() = rootComponent

    val latestWindowChrome: RemoteWindowChromeMessage?
        get() = latestChrome

    val activeRemoteStyleSheets: Map<String, String>
        get() = lock.withLock { LinkedHashMap(appliedStyleSheets) }

    val activeRemoteThemeMode: ThemeMode?
        get() = remoteThemeMode

    val activeRemoteThemeColorHex: String?
        get() = remoteThemeColorHex

    fun reportConnectivity(offline: Boolean) {
        sendEvent(
            RemoteEventMessage(
                componentId = RemoteApplicationNativeImpl.APP_COMPONENT_ID,
                eventKind = RemoteEventKind.EXTENSION_EVENT,
                stringValue = "connectivity",
                boolValue = offline
            )
        )
    }

    fun componentCount(): Int = lock.withLock { componentMap.size }

    fun snapshotComponents(): Map<String, AbstractComponent> = lock.withLock { LinkedHashMap(componentMap) }

    fun flushPendingUiUpdates() {
        if (GenericUI.activeFactory != null) {
            GenericUiThreading.flushAllQueues()
        }
    }

    override fun findComponent(componentId: String): AbstractComponent? =
        lock.withLock { componentMap[componentId] }

    suspend fun connect(): RemoteUiClient {
        if (connection?.isOpen == true) return this
        val deferred = CompletableDeferred<RemoteHelloAckMessage>()
        helloAckDeferred = deferred

        val conn = RemoteTransportConnector.connect(config)
        connection = conn
        disconnected = false

        conn.onFrame { frame ->
            val msg = try {
                RemoteMessageCodec.decodeFromFrame(frame)
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
                onError?.invoke(err)
                return@onFrame
            }
            handleIncomingMessage(msg)
        }
        conn.onClose {
            val wasOpen = !disconnected
            disconnected = true
            if (!deferred.isCompleted) {
                deferred.completeExceptionally(IllegalStateException("Remote connection closed before HELLO_ACK"))
            }
            if (wasOpen) {
                onDisconnected?.invoke("transport_closed")
            }
        }
        conn.onError { err ->
            if (!deferred.isCompleted) {
                deferred.completeExceptionally(err)
            }
            onError?.invoke(err)
        }

        send(
            RemoteHelloMessage(
                sessionToken = config.sessionToken,
                clientName = config.clientName
            )
        )

        val ack = withTimeout(config.connectTimeoutMs.coerceAtLeast(1000L)) {
            deferred.await()
        }
        if (!ack.accepted) {
            conn.close()
            throw IllegalStateException("Remote server rejected connection: ${ack.rejectionReason ?: "unauthorized"}")
        }
        sessionId = ack.sessionId
        serverName = ack.serverName
        send(RemoteCapabilitiesMessage(capabilities))
        RemoteComponentRegistry.notifyClientConnected(this)
        return this
    }

    fun attachToFragment(fragment: RemoteFragment) {
        val (currentRoot, chrome) = lock.withLock {
            attachedFragment = fragment
            rootComponent to latestChrome
        }
        runOnClientUi {
            currentRoot?.let { fragment.mountRemoteRoot(it) }
            chrome?.let { applyChromeToFragment(fragment, it) }
        }
    }

    internal fun detachFragment(fragment: RemoteFragment) {
        lock.withLock {
            if (attachedFragment === fragment) {
                attachedFragment = null
            }
        }
    }

    private fun runOnClientUi(block: () -> Unit) {
        val hasRealGuiFactory = GenericUI.activeFactory != null
        if (hasRealGuiFactory && GenericUiThreading.isSplitThreadingEnabled && !GenericUiThreading.isOnUiThread()) {
            GenericUiThreading.runOnUi(block)
        } else {
            block()
        }
    }

    private fun handleIncomingMessage(message: RemoteMessage) {
        when (message) {
            is RemoteHelloAckMessage -> {
                helloAckDeferred?.complete(message)
            }
            is RemoteCreateComponentMessage -> {
                runOnClientUi {
                    val created = RemoteClientComponentFactory.createComponent(message, this)
                    if (created != null) {
                        lock.withLock {
                            componentMap[message.componentId] = created
                        }
                    }
                }
            }
            is RemoteUpdatePropsMessage -> {
                runOnClientUi {
                    if (message.componentId == RemoteApplicationNativeImpl.APP_COMPONENT_ID) {
                        applyAppProps(message.props)
                    } else {
                        val target = findComponent(message.componentId) ?: return@runOnClientUi
                        RemoteClientComponentFactory.applyProps(message.componentId, target, message.props, this)
                    }
                }
            }
            is RemoteUpdateStyleMessage -> {
                runOnClientUi {
                    val target = findComponent(message.componentId) ?: return@runOnClientUi
                    RemoteClientComponentFactory.applyStyle(target, message)
                }
            }
            is RemoteTreeMutationMessage -> {
                runOnClientUi {
                    val snapshot = lock.withLock { LinkedHashMap(componentMap) }
                    RemoteClientComponentFactory.applyTreeMutation(message, snapshot) { newRoot ->
                        lock.withLock { rootComponent = newRoot }
                        attachedFragment?.mountRemoteRoot(newRoot)
                    }
                }
            }
            is RemoteWindowChromeMessage -> {
                runOnClientUi {
                    lock.withLock { latestChrome = message }
                    attachedFragment?.let { frag -> applyChromeToFragment(frag, message) }
                }
            }
            is RemoteExtensionCommandMessage -> {
                runOnClientUi {
                    val comp = findComponent(message.componentId)
                    if (comp != null) {
                        RemoteComponentRegistry.dispatchClientCommand(
                            extensionKey = message.extensionKey,
                            componentId = message.componentId,
                            component = comp,
                            payload = message.commandPayload,
                            session = this
                        )
                    } else {
                        RemoteComponentRegistry.dispatchClientServiceCommand(
                            extensionKey = message.extensionKey,
                            serviceId = message.componentId,
                            payload = message.commandPayload,
                            session = this
                        )
                    }
                }
            }
            is RemoteGoodbyeMessage -> {
                disconnected = true
                onDisconnected?.invoke(message.reason)
                close(sendGoodbye = false)
            }
            else -> Unit
        }
    }

    private fun applyAppProps(props: List<RemotePropEntry>) {
        val byKey = props.associateBy { it.key }
        byKey["themeMode"]?.stringValue?.let { modeName ->
            ThemeMode.entries.firstOrNull { it.name == modeName }?.let { mode ->
                remoteThemeMode = mode
                Application.current?.setThemeMode(mode)
            }
        }
        if ("themeColorHex" in byKey) {
            val hex = byKey["themeColorHex"]?.stringValue
            remoteThemeColorHex = hex
            Application.current?.setThemeColor(hex)
        }
        val addPath = byKey["addStyleSheetPath"]?.stringValue
        val addName = byKey["addStyleSheetName"]?.stringValue
        val addCss = byKey["addStyleSheetCss"]?.stringValue
        if (addPath != null || addName != null) {
            val key = (addPath ?: addName).orEmpty()
            lock.withLock {
                appliedStyleSheets[key] = addCss.orEmpty()
            }
        }
        val removePath = byKey["removeStyleSheetPath"]?.stringValue
        val removeName = byKey["removeStyleSheetName"]?.stringValue
        if (removePath != null || removeName != null) {
            val key = (removePath ?: removeName).orEmpty()
            lock.withLock {
                appliedStyleSheets.remove(key)
            }
        }
    }

    private fun buildClientTitleBar(snap: RemoteTitleBarSnapshot?): TitleBar? {
        snap ?: return null
        val placement = if (snap.controlsPlacement == TitleBarControlsPlacement.PLATFORM_DEFAULT) {
            capabilities.titleCapabilities.defaultControlsPlacement
        } else {
            snap.controlsPlacement
        }
        val tb = TitleBar(
            embedMenuBar = snap.embedMenuBar,
            showWindowTitle = snap.showWindowTitle,
            showWindowIcon = snap.showWindowIcon,
            heightPx = snap.heightPx,
            controlsPlacement = placement,
            customTitleBar = snap.customTitleBar,
            showMinimizeButton = snap.showMinimizeButton,
            showMaximizeButton = snap.showMaximizeButton,
            showCloseButton = snap.showCloseButton,
            iconPath = snap.iconPath
        )
        for (id in snap.leadingComponentIds) {
            findComponent(id)?.let { tb.addLeading(it) }
        }
        for (id in snap.centerComponentIds) {
            findComponent(id)?.let { tb.addCenter(it) }
        }
        for (id in snap.trailingComponentIds) {
            findComponent(id)?.let { tb.addTrailing(it) }
        }
        return tb
    }

    private fun applyChromeToFragment(fragment: RemoteFragment, chrome: RemoteWindowChromeMessage) {
        val tb = buildClientTitleBar(chrome.titleBar)
        val mb = chrome.menuBarComponentId?.let { findComponent(it) as? MenuBar }
        val nb = chrome.navBarComponentId?.let { findComponent(it) as? Navbar }
        val bnb = chrome.bottomNavigationBarComponentId?.let { findComponent(it) as? BottomNavigationBar }
        fragment.applyRemoteChrome(
            title = chrome.title,
            windowIcon = chrome.windowIcon,
            fullscreen = chrome.fullscreen,
            cutoutMode = chrome.cutoutMode,
            titleBar = tb,
            menuBar = mb,
            navBar = nb,
            bottomNavigationBar = bnb
        )
    }

    fun send(message: RemoteMessage) {
        val conn = connection ?: return
        if (!conn.isOpen || disconnected) return
        val frame = RemoteMessageCodec.encodeToFrame(message, sendSequence.fetchAndAdd(1L))
        conn.sendFrame(frame)
    }

    override fun sendEvent(event: RemoteEventMessage) {
        send(event)
    }

    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        send(
            RemoteExtensionCommandMessage(
                extensionKey = extensionKey,
                componentId = componentId,
                commandPayload = payload
            )
        )
    }

    fun close(sendGoodbye: Boolean = true, reason: String = "client_disconnect") {
        val conn = connection
        if (sendGoodbye && conn != null && conn.isOpen && !disconnected) {
            try {
                send(RemoteGoodbyeMessage(reason = reason, clean = true))
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
            }
        }
        disconnected = true
        RemoteComponentRegistry.notifyClientDisconnected(this)
        try {
            conn?.close()
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
        }
        connection = null
        lock.withLock {
            componentMap.clear()
            rootComponent = null
        }
    }
}
