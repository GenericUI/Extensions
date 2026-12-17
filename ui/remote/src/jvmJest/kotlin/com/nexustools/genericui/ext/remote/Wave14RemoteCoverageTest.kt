package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.client.RemoteClientComponentFactory
import com.nexustools.genericui.ext.remote.client.RemoteConnectFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.peer.RemoteStyledButtonNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTreeViewNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportListener
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.RemoteTransportListener
import com.nexustools.genericui.ext.remote.transport.SystemRemoteTransportDriver
import com.nexustools.genericui.ext.remote.transport.WebSocketClientRemoteTransportConnection
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.model.KNodeNetConnectOptions
import com.nexustools.knode.model.KNodeNetListenOptions
import com.nexustools.knode.model.KNodeNetServerOptions
import com.nexustools.knode.modules.net.KNodeNet
import com.nexustools.knode.modules.net.KNodeNetModuleProvider
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import com.nexustools.knode.websockets.client.WebSocketClient
import com.nexustools.knode.websockets.client.WebSocketClientOptions
import com.nexustools.knode.websockets.server.WebSocketServer
import com.nexustools.knode.websockets.server.WebSocketServerOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class W14RemoteServerBridge : RemoteServerSessionBridge {
    override val sessionId: String = "w14-srv"
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot()
    override fun allocateComponentId(prefix: String): String = "$prefix-w14"
    override fun send(message: com.nexustools.genericui.ext.remote.protocol.RemoteMessage) {}
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}
    override fun unregisterEventListener(componentId: String) {}
    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {}
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
}

private class W14RemoteClientBridge : RemoteClientSessionBridge {
    override fun findComponent(componentId: String): AbstractComponent? = null
    override fun sendEvent(event: RemoteEventMessage) {}
    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
}

@JestSuite
val wave14RemoteCoverageSuite: JestSuiteNode = jestSuite("Wave14RemoteCoverageTest") {

    it("covers RemoteStyleMapper realized StyledComponent/StyledButton/StyledTextField specs, RemoteStyledButtonNativeImpl getters, RemoteTreeViewNativeImpl context menu, and RemoteComponentProxyHandler defaults") {
        val prevFactory = GenericUI.activeFactory
        try {
            val srvBridge = W14RemoteServerBridge()
            val remoteFactory: NativeFactory = RemoteNativeFactory(srvBridge)
            GenericUI.initialize(remoteFactory)

            val visual = RemoteStyleMapper.toVisualSnapshot(
                StyledVisualSpec(
                    backgroundColor = RgbaColor(15, 25, 35, 255),
                    textColor = RgbaColor(230, 235, 240, 255),
                    borderColor = RgbaColor(70, 80, 90, 255),
                    borderWidthPx = 2f,
                    borderRadiusPx = 6f
                )
            )
            val fullMsg = RemoteUpdateStyleMessage(
                componentId = "w14-cmp",
                stylePayload = RemoteStylePayload(
                    styledBaseVisuals = visual,
                    styledHoverVisuals = visual,
                    styledFocusVisuals = visual,
                    styledActiveVisuals = visual,
                    styledDisabledVisuals = visual
                )
            )

            val hostRoot = object : Container() {
                override fun resolveActiveFactory(): NativeFactory = remoteFactory
            }

            // Realize nativeImpl before RemoteClientComponentFactory.applyStyle so RemoteStyleMapper hits lines 267-286
            val sc = StyledComponent().also {
                hostRoot.addChild(it)
                it.ensureNativeImpl()
            }
            RemoteClientComponentFactory.applyStyle(sc, fullMsg)

            val sb = StyledButton("W14Btn").also {
                hostRoot.addChild(it)
                it.ensureNativeImpl()
            }
            RemoteClientComponentFactory.applyStyle(sb, fullMsg)
            val sbNative = sb.nativeImpl as RemoteStyledButtonNativeImpl
            expect(sbNative.getHoverVisuals()).toBeNotNull()
            expect(sbNative.getFocusVisuals()).toBeNotNull()
            expect(sbNative.getActiveVisuals()).toBeNotNull()
            expect(sbNative.getDisabledVisuals()).toBeNotNull()

            val stf = StyledTextField("W14Input").also {
                hostRoot.addChild(it)
                it.ensureNativeImpl()
            }
            RemoteClientComponentFactory.applyStyle(stf, fullMsg)

            // RemoteTreeViewNativeImpl event dispatch (selected, double-clicked, context-menu, scroll)
            val treeImpl = RemoteTreeViewNativeImpl("tv-1", srvBridge)
            val node = TreeNode<String>(id = "n1", label = "Node 1")
            treeImpl.setRootNodes(listOf(node))
            var ctxTriggered = false
            treeImpl.setOnContextMenu { ctxTriggered = true }
            treeImpl.dispatchRemoteEvent(
                RemoteEventMessage(componentId = "tv-1", eventKind = RemoteEventKind.CONTEXT_MENU, x = 12f, y = 24f, stringValue = "n1")
            )
            expect(ctxTriggered).toBe(true)
            treeImpl.dispatchRemoteEvent(
                RemoteEventMessage(componentId = "tv-1", eventKind = RemoteEventKind.CONTEXT_MENU, x = 1f, y = 2f, stringValue = "missing")
            )

            // RemoteComponentProxyHandler default implementations
            val proxyHandler = object : RemoteComponentProxyHandler {
                override val extensionKey: String = "w14-ext"
                override fun supportsServerComponent(component: AbstractComponent): Boolean = false
                override fun createServerNativeImpl(component: AbstractComponent, session: RemoteServerSessionBridge): NativeImpl<*>? = null
                override fun createClientComponent(componentId: String, classPrefix: String, htmlTag: String, initProps: List<RemotePropEntry>, session: RemoteClientSessionBridge): AbstractComponent? = null
                override fun handleClientExtensionCommand(componentId: String, component: AbstractComponent, payload: ByteArray, session: RemoteClientSessionBridge) {}
            }
            val cliBridge = W14RemoteClientBridge()
            expect(proxyHandler.applyClientProps("c1", Container(), emptyList(), cliBridge)).toBe(false)
            proxyHandler.handleServerExtensionCommand("c1", byteArrayOf(1), srvBridge)
            proxyHandler.handleClientServiceCommand("svc1", byteArrayOf(2), cliBridge)
            proxyHandler.onClientConnected(cliBridge)
            proxyHandler.onClientDisconnected(cliBridge)
            proxyHandler.onServerSessionStarted(srvBridge)
            proxyHandler.onServerSessionClosed(srvBridge)

            // RemoteTransportListener.dispose() default method
            val memListener: RemoteTransportListener = InMemoryRemoteTransportListener("w14-disp-mem")
            (memListener as KNodeDisposable).dispose()
            InMemoryRemoteTransportRegistry.unregister("w14-disp-mem", memListener as InMemoryRemoteTransportListener)
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.activeFactory = null
        }
    }

    it("covers RemoteConnectFragment TCP default branch, button click handlers, FragmentHostFragment push, and RemoteUiClient unhandled message + pre-HELLO error", timeoutMs = 15_000L) {
        val srv = RemoteUiServer(
            RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "w14-connect-srv",
                serverName = "W14ConnectSrv"
            )
        ) {
            object : Fragment() {
                init {
                    pageTitle = "W14 Page"
                    addChild(Text("W14 Body"))
                }
            }
        }.start()

        try {
            // 1. RemoteConnectFragment with TCP initialConfig (hits else -> "" branch) + quick loopback click pushing RemoteFragment onto FragmentHostFragment
            val hostFrag = FragmentHostFragment()
            val connectFrag = RemoteConnectFragment(
                initialConfig = RemoteConnectConfig(
                    transport = RemoteTransportKind.TCP,
                    host = "127.0.0.1",
                    port = 1,
                    connectTimeoutMs = 150L
                ),
                onQuickLoopbackRequested = {
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.IN_MEMORY,
                        inMemoryEndpointName = "w14-connect-srv",
                        connectTimeoutMs = 2_000L
                    )
                }
            )
            hostFrag.setRootFragment(connectFrag)

            fun collectAll(comp: AbstractComponent, out: MutableList<AbstractComponent>) {
                out.add(comp)
                if (comp is com.nexustools.genericui.core.AbstractContainer) {
                    comp.children.forEach { collectAll(it, out) }
                }
            }
            val nodes = mutableListOf<AbstractComponent>()
            collectAll(connectFrag, nodes)
            val buttons = nodes.filterIsInstance<com.nexustools.genericui.component.action.Button>()
            expect(buttons.size >= 2).toBe(true)

            // Trigger Connect button click (fails fast against closed port 1, exercises connectButton.onClick)
            buttons[0].onClick?.invoke()
            withTimeout(2_000L) {
                while (!buttons[0].isEnabled) {
                    GenericUiThreading.flushAllQueues()
                    delay(15L)
                }
            }
            // Trigger Loopback button click (succeeds and pushes RemoteFragment onto FragmentHostFragment)
            buttons[1].onClick?.invoke()
            withTimeout(4_000L) {
                while (hostFrag.currentFragment !is com.nexustools.genericui.ext.remote.client.RemoteFragment) {
                    GenericUiThreading.flushAllQueues()
                    delay(15L)
                }
            }
            val pushedRemoteFrag = hostFrag.currentFragment as com.nexustools.genericui.ext.remote.client.RemoteFragment
            pushedRemoteFrag.remoteClient!!.close()

            // 2. RemoteUiClient unhandled message (else -> Unit) from server + raw tcp error before HELLO_ACK
            var srvSess: com.nexustools.genericui.ext.remote.server.RemoteClientSession? = null
            srv.onClientConnected = { srvSess = it }
            val liveClient = connectFrag.connectAndPush(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = "w14-connect-srv",
                    connectTimeoutMs = 2_000L
                )
            )
            try {
                withTimeout(3_000L) {
                    while (srvSess == null) delay(15L)
                }
                // Server sends a client-originating RemoteEventMessage -> client hits else -> Unit branch
                srvSess!!.send(RemoteEventMessage(componentId = "w14-unhandled", eventKind = RemoteEventKind.CLICK))
                delay(40L)

                if (KNodeModuleRegistry.getOrNull(KNodeModuleId.NET) == null) {
                    KNodeModuleRegistry.registerProvider(KNodeNetModuleProvider)
                }
                val rawNetSrv = KNodeNet.createServer(KNodeNetServerOptions(noDelay = true))
                rawNetSrv.onConnection { sock ->
                    sock.onData { _ ->
                        sock.write(KNodeBuffer.wrap(byteArrayOf(0, 0, 0, 0)))
                        sock.end()
                    }
                }
                val listeningDef = CompletableDeferred<Unit>()
                rawNetSrv.onListening { listeningDef.complete(Unit) }
                rawNetSrv.listen(KNodeNetListenOptions(port = 0, host = "127.0.0.1"))
                withTimeout(3_000L) { listeningDef.await() }
                val port = rawNetSrv.address()!!.port
                try {
                    val client = RemoteUiClient(
                        RemoteConnectConfig(
                            transport = RemoteTransportKind.TCP,
                            host = "127.0.0.1",
                            port = port,
                            connectTimeoutMs = 1_500L
                        )
                    )
                    var clientErrSeen = false
                    client.onError = { clientErrSeen = true }
                    var connectFailed = false
                    try {
                        client.connect()
                    } catch (_: Throwable) {
                        connectFailed = true
                    }
                    expect(connectFailed).toBe(true)
                    expect(clientErrSeen).toBe(true)
                    client.close()
                } finally {
                    rawNetSrv.close()
                }
            } finally {
                liveClient.close()
            }
        } finally {
            srv.close()
        }
    }

    it("covers WebSocketClientRemoteTransportConnection error dispatch, NetSocket/IPC peer close, and SystemRemoteTransportDriver connect timeout", timeoutMs = 20_000L) {
        if (KNodeModuleRegistry.getOrNull(KNodeModuleId.NET) == null) {
            KNodeModuleRegistry.registerProvider(KNodeNetModuleProvider)
        }
        IpcExtension.registerProviders()

        // 1. WebSocketClientRemoteTransportConnection malformed binary from raw WebSocketServer -> dispatchError
        val wsSrv = WebSocketServer(WebSocketServerOptions(host = "127.0.0.1", port = 0))
        wsSrv.onConnection { conn, _ ->
            conn.send(byteArrayOf(1, 2, 3))
        }
        val wsPort = wsSrv.listenAwait(0, "127.0.0.1")
        try {
            val wsClient = WebSocketClient(
                WebSocketClientOptions(
                    url = "ws://127.0.0.1:$wsPort/",
                    handshakeTimeoutMs = 3_000L
                )
            )
            val wsConn = WebSocketClientRemoteTransportConnection(wsClient)
            val errDef = CompletableDeferred<Throwable>()
            wsConn.onError { err -> if (!errDef.isCompleted) errDef.complete(err) }
            wsClient.connectAwait()
            val err = withTimeout(4_000L) { errDef.await() }
            expect(err.message != null).toBe(true)
            wsConn.close()
        } finally {
            wsSrv.close()
        }

        // 2. NetSocketRemoteTransportConnection remote close & IpcRemoteTransportConnection remote close
        val tcpListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(transport = RemoteTransportKind.TCP, host = "127.0.0.1", port = 0)
        )
        try {
            val srvDef = CompletableDeferred<RemoteTransportConnection>()
            tcpListener.onConnection { srvDef.complete(it) }
            val connectedDef = CompletableDeferred<Unit>()
            val rawSock = KNodeNet.connect(
                KNodeNetConnectOptions(port = tcpListener.boundPort, host = "127.0.0.1", noDelay = true, timeoutMs = 3_000L)
            )
            rawSock.onConnect { if (!connectedDef.isCompleted) connectedDef.complete(Unit) }
            withTimeout(3_000L) { connectedDef.await() }
            val srvConn = withTimeout(3_000L) { srvDef.await() }
            val closedDef = CompletableDeferred<Unit>()
            srvConn.onClose { if (!closedDef.isCompleted) closedDef.complete(Unit) }
            rawSock.destroy()
            withTimeout(3_000L) { closedDef.await() }
            srvConn.close()
        } finally {
            tcpListener.close()
        }

        val ipcChannel = "w14-ipc-close-${kotlin.random.Random.nextInt(100000)}"
        val ipcListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(transport = RemoteTransportKind.IPC, ipcChannelName = ipcChannel)
        )
        try {
            val srvDef = CompletableDeferred<RemoteTransportConnection>()
            ipcListener.onConnection { srvDef.complete(it) }
            val addr = IpcChannelAddress.resolveDesktopEndpoint(ipcChannel).copy(
                endpointAddress = ipcListener.boundAddress.removePrefix("ipc://")
            )
            val rawIpc = IpcClient.connectAsync(addr, timeoutMs = 3_000)!!
            val srvConn = withTimeout(3_000L) { srvDef.await() }
            val closedDef = CompletableDeferred<Unit>()
            srvConn.onClose { if (!closedDef.isCompleted) closedDef.complete(Unit) }
            rawIpc.close()
            withTimeout(3_000L) { closedDef.await() }
            srvConn.close()
        } finally {
            ipcListener.close()
        }

        // 3. SystemRemoteTransportDriver TCP & TLS connect failure / timeout to closed port
        var tcpTimeoutThrew = false
        try {
            SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.TCP,
                    host = "127.0.0.1",
                    port = 1,
                    connectTimeoutMs = 50L
                )
            ).close()
        } catch (_: Throwable) {
            tcpTimeoutThrew = true
        }
        expect(tcpTimeoutThrew).toBe(true)
    }
}
