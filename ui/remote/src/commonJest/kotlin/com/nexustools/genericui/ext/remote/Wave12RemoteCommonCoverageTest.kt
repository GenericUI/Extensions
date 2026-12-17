package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.ext.remote.client.RemoteConnectFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteMarkdownViewNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteMenuItemNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteNavbarNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteSpinnerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.peer.RemoteStyledButtonNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyledContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyledTextInputNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTabNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTextNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTreeViewNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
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
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class W12RemoteServerBridge(
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot()
) : RemoteServerSessionBridge {
    override val sessionId: String = "w12-srv-bridge"
    val sent = mutableListOf<RemoteMessage>()
    override fun allocateComponentId(prefix: String): String = "$prefix-w12"
    override fun send(message: RemoteMessage) { sent.add(message) }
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

private class W12RemoteClientBridge : RemoteClientSessionBridge {
    override fun findComponent(componentId: String): AbstractComponent? = null
    override fun sendEvent(event: RemoteEventMessage) {}
    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
}

private class W12ProxyHandler : RemoteComponentProxyHandler {
    override val extensionKey: String = "w12-ext"
    override fun supportsServerComponent(component: AbstractComponent): Boolean = false
    override fun createServerNativeImpl(component: AbstractComponent, session: RemoteServerSessionBridge): NativeImpl<*>? = null
    override fun createClientComponent(
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent? = null
    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {}
}

private fun w12FindDescendants(root: AbstractComponent, out: MutableList<AbstractComponent>) {
    out.add(root)
    if (root is AbstractContainer) {
        for (c in root.children) w12FindDescendants(c, out)
    }
}

@JestSuite
val wave12RemoteCommonCoverageSuite: JestSuiteNode = jestSuite("Wave12RemoteCommonCoverage") {

    test("RemoteStyleMapper toVisualSnapshot, merge nulls, applyStyle enums & styled visuals across Styled* targets") {
        val prevFactory = GenericUI.activeFactory
        val recFactory = RemoteTestRecordingFactory(RemoteClientCapabilitiesSnapshot())
        GenericUI.initialize(recFactory, "W12RemoteStyle")
        try {
            val spec = StyledVisualSpec(
                backgroundColor = RgbaColor(10, 20, 30, 255),
                textColor = RgbaColor(240, 240, 240, 255),
                borderColor = RgbaColor(50, 60, 70, 255),
                borderWidthPx = 2f,
                borderStyle = CssBorderStyle.DASHED,
                borderRadiusPx = 6f,
                opacity = 0.9f
            )
            val snap = RemoteStyleMapper.toVisualSnapshot(spec)!!
            expect(snap.backgroundColorArgb).toBeNotNull()
            expect(snap.textColorArgb).toBeNotNull()
            expect(RemoteStyleMapper.toVisualSnapshot(null)).toBeNull()

            val mergedStyle = RemoteStyleMapper.mergeComponentStyle(null, ComponentStyle().apply {
                width = CssLength(100f, CssUnit.PX)
            })
            expect(mergedStyle.widthPx).toEqual(100f)

            val bsComp = Container()
            val mergedBs = RemoteStyleMapper.mergeBootstrap(null, bsComp.bootstrap)
            expect(mergedBs.bootstrapOutline).toBe(false)

            val fullPayload = RemoteStylePayload(
                bootstrapType = BootstrapType.SUCCESS.name,
                bootstrapSize = BootstrapSize.LARGE.name,
                bootstrapOutline = true,
                bootstrapDisplay = DisplayMode.FLEX.name,
                bootstrapGap = SpacingScale.TWO.name,
                bootstrapPadding = SpacingScale.THREE.name,
                bootstrapMargin = SpacingScale.ONE.name,
                bootstrapTextAlignment = TextAlignment.CENTER.name,
                flexDirection = FlexDirection.COLUMN.name,
                flexWrap = FlexWrap.WRAP.name,
                justifyContent = JustifyContent.BETWEEN.name,
                alignItems = AlignItems.CENTER.name,
                alignSelf = AlignSelf.END.name,
                display = CssDisplay.GRID.name,
                position = CssPosition.RELATIVE.name,
                overflowX = OverflowBehavior.HIDDEN.name,
                overflowY = OverflowBehavior.AUTO.name,
                textAlign = TextAlignment.END.name,
                styledBaseVisuals = snap,
                styledHoverVisuals = snap,
                styledFocusVisuals = snap,
                styledActiveVisuals = snap,
                styledDisabledVisuals = snap
            )

            val sContainer = StyledContainer().apply { ensureNativeImpl() }
            val sComponent = StyledComponent().apply { ensureNativeImpl() }
            val sButton = StyledButton("Go").apply { ensureNativeImpl() }
            val sTextField = StyledTextField("val").apply { ensureNativeImpl() }
            for (target in listOf(sContainer, sComponent, sButton, sTextField)) {
                RemoteStyleMapper.applyStyleMessage(target, RemoteUpdateStyleMessage(componentId = "id", stylePayload = fullPayload))
            }
            expect(sContainer.bootstrap.getType()).toEqual(BootstrapType.SUCCESS)
            expect(sContainer.style.display).toEqual(CssDisplay.GRID)
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory)
        }
    }

    it("covers RemoteConnectFragment transports, buildConnectConfig, failure/success flows, and InMemoryRemoteTransportListener", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val recFactory = RemoteTestRecordingFactory(RemoteClientCapabilitiesSnapshot())
        GenericUI.initialize(recFactory, "W12RemoteConnect")

        val srv = RemoteUiServer(
            RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "w12-connect-mem",
                serverName = "W12MemSrv"
            )
        ) {
            object : Fragment() {
                init {
                    pageTitle = "W12 Page"
                    addChild(Text("Connected W12"))
                }
            }
        }.start()

        try {
            // Cover initialConfig branches: IPC, WEBSOCKET, IN_MEMORY, TCP (else)
            val fragIpc = RemoteConnectFragment(RemoteConnectConfig(transport = RemoteTransportKind.IPC, ipcChannelName = "ch1"))
            val fragWs = RemoteConnectFragment(RemoteConnectConfig(transport = RemoteTransportKind.WEBSOCKET, wsUrl = "ws://127.0.0.1:99/ws"))
            val fragMem = RemoteConnectFragment(RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "w12-connect-mem"))
            expect(fragIpc.buildConnectConfig().transport).toEqual(RemoteTransportKind.IPC)
            expect(fragWs.buildConnectConfig().wsUrl).toEqual("ws://127.0.0.1:99/ws")
            expect(fragMem.buildConnectConfig().inMemoryEndpointName).toEqual("w12-connect-mem")

            // Mount fragMem inside FragmentHostFragment with no onConnected callback so pushFragment path executes
            val host = FragmentHostFragment()
            host.setRootFragment(fragMem)
            fragMem.onCreate(null)
            val nodes = mutableListOf<AbstractComponent>()
            w12FindDescendants(fragMem, nodes)
            val select = nodes.filterIsInstance<Select>().first()
            val textFields = nodes.filterIsInstance<TextField>()
            textFields[0].value = "" // host -> fallback 127.0.0.1
            textFields[1].value = "bad-port" // port -> fallback initialConfig.port
            select.onSelectionChanged?.invoke(RemoteTransportKind.IN_MEMORY.name)
            val built = fragMem.buildConnectConfig()
            expect(built.host).toEqual("127.0.0.1")

            val client1 = fragMem.connectAndPush(built)
            try {
                withTimeout(4_000L) {
                    while (client1.snapshotComponents().values.none { it is Text && it.text == "Connected W12" }) {
                        delay(15L)
                    }
                }
                expect(client1.isConnected).toBe(true)
            } finally {
                client1.close()
            }

            // Test onConnected callback + quickLoopback button + failure statusLabel
            var cbClient: RemoteUiClient? = null
            val fragCb = RemoteConnectFragment(
                initialConfig = RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "w12-missing-endpoint"),
                onQuickLoopbackRequested = {
                    RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "w12-connect-mem")
                },
                onConnected = { cl, _ -> cbClient = cl }
            )
            fragCb.onCreate(null)
            val cbNodes = mutableListOf<AbstractComponent>()
            w12FindDescendants(fragCb, cbNodes)
            val buttons = cbNodes.filterIsInstance<Button>()
            expect(buttons.size >= 2).toBe(true)
            // Trigger failure asynchronously via connectWithConfig
            fragCb.connectWithConfig(fragCb.buildConnectConfig())
            delay(80L)
            // Connect with callback via connectAndPush
            val cl2 = fragCb.connectAndPush(RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "w12-connect-mem"))
            try {
                expect(cbClient === cl2).toBe(true)
            } finally {
                cl2.close()
            }

            // InMemoryRemoteTransportListener direct pendingConnections + dispose + closed error
            val memListener = InMemoryRemoteTransportListener("w12-direct-mem")
            try {
                expect(memListener.endpointName).toEqual("w12-direct-mem")
                expect(memListener.boundPort).toEqual(0)
                expect(memListener.boundAddress).toEqual("in-memory://w12-direct-mem")
                val clientConn = memListener.acceptClient() // queued in pendingConnections
                val got = mutableListOf<RemoteTransportConnection>()
                val disp = memListener.onConnection { got.add(it) }
                expect(got.size).toEqual(1)
                disp.dispose()
                disp.dispose()
                clientConn.close()
                got.first().close()
            } finally {
                memListener.close()
            }
            var threwAfterClose = false
            try {
                memListener.acceptClient()
            } catch (_: IllegalStateException) {
                threwAfterClose = true
            }
            expect(threwAfterClose).toBe(true)
        } finally {
            srv.close()
            if (prevFactory != null) GenericUI.initialize(prevFactory)
        }
    }

    test("RemoteServerSessionBridge defaults, RemoteComponentProxyHandler defaults, and remaining peer NativeImpl edge methods") {
        val srvBridge = W12RemoteServerBridge()
        expect(srvBridge.allocateComponentId()).toEqual("cmp-w12")
        srvBridge.emitCreateComponent("c1", RemoteComponentKind.CONTAINER, "div", "div")

        val proxy = W12ProxyHandler()
        val cliBridge = W12RemoteClientBridge()
        expect(proxy.applyClientProps("c1", Container(), emptyList(), cliBridge)).toBe(false)
        proxy.handleServerExtensionCommand("c1", ByteArray(0), srvBridge)
        proxy.onClientConnected(cliBridge)
        proxy.onClientDisconnected(cliBridge)
        proxy.handleClientServiceCommand("svc", ByteArray(0), cliBridge)
        proxy.onServerSessionStarted(srvBridge)
        proxy.onServerSessionClosed(srvBridge)

        val tree = RemoteTreeViewNativeImpl("tv1", srvBridge)
        tree.dispatchRemoteEvent(RemoteEventMessage("tv1", RemoteEventKind.TREE_NODE_SELECTED, stringValue = "missing"))
        tree.dispatchRemoteEvent(RemoteEventMessage("tv1", RemoteEventKind.TREE_NODE_DOUBLE_CLICKED, stringValue = "missing"))
        tree.dispatchRemoteEvent(RemoteEventMessage("tv1", RemoteEventKind.CONTEXT_MENU, stringValue = "missing"))
        tree.dispatchRemoteEvent(RemoteEventMessage("tv1", RemoteEventKind.SCROLL, y = 12f, height = 100))

        val tab = RemoteTabNativeImpl("tab1", closable = true, session = srvBridge)
        tab.setCustomHeaderComponentNative(null)
        tab.dispatchRemoteEvent(RemoteEventMessage("tab1", RemoteEventKind.TAB_CLOSE_CLICKED))
        tab.dispatchRemoteEvent(RemoteEventMessage("tab1", RemoteEventKind.TAB_TITLE_EDITED, stringValue = "New"))
        tab.dispatchRemoteEvent(RemoteEventMessage("tab1", RemoteEventKind.CLICK))

        val md = RemoteMarkdownViewNativeImpl("md1", srvBridge)
        md.setMarkdown("# hi")
        expect(md.getMarkdown()).toEqual("# hi")
        val sc = RemoteStyledContainerNativeImpl("sc1", "div", "div", srvBridge)
        sc.setStyledVisuals(StyledVisualSpec())
        expect(sc.getStyledVisuals()).toEqual(StyledVisualSpec())
        val sb = RemoteStyledButtonNativeImpl("sb1", "btn", srvBridge)
        sb.setBaseVisuals(StyledVisualSpec())
        sb.setHoverVisuals(StyledVisualSpec())
        sb.setFocusVisuals(StyledVisualSpec())
        sb.setActiveVisuals(StyledVisualSpec())
        sb.setDisabledVisuals(StyledVisualSpec())
        expect(sb.getBaseVisuals()).toEqual(StyledVisualSpec())
        val stf = RemoteStyledTextInputNativeImpl("stf1", "form-control", multiline = false, session = srvBridge)
        stf.setBaseVisuals(StyledVisualSpec())
        stf.setHoverVisuals(StyledVisualSpec())
        stf.setFocusVisuals(StyledVisualSpec())
        stf.setActiveVisuals(StyledVisualSpec())
        stf.setDisabledVisuals(StyledVisualSpec())
        expect(stf.getBaseVisuals()).toEqual(StyledVisualSpec())
        val sp = RemoteSpinnerNativeImpl("sp1", srvBridge)
        sp.setGrowStyle(true)
        sp.setLabel("Loading")
        val nav = RemoteNavbarNativeImpl("nav1", srvBridge)
        nav.setBrandTitle("W12")
        nav.setBrandIcon("star")
        nav.setShowBrand(true)
        expect(nav.getBrandTitle()).toEqual("W12")
        val mi = RemoteMenuItemNativeImpl("mi1", checkable = true, radio = false, session = srvBridge)
        mi.setShortcut(KeyShortcut(key = "S", ctrlOrCmd = true))
        mi.setChecked(true)
        expect(mi.isChecked()).toBe(true)
        val txt = RemoteTextNativeImpl("txt1", "span", "", srvBridge)
        txt.setText("hello")
        txt.setMaxLines(3)
        expect(txt.getText()).toEqual("hello")
        expect(srvBridge.sent.isNotEmpty()).toBe(true)
    }
}
