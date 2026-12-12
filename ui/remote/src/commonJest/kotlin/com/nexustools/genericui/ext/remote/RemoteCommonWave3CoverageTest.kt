package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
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
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.ext.remote.client.RemoteConnectFragment
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteBottomNavigationBarNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteContextMenuNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDockAreaNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDockGroupNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteLazyGridNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteLazyListNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteRangeSliderNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteSelectNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.peer.RemoteSystemTrayNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTextInputNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTreeViewNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteExtensionCommandMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameAccumulator
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteStyledVisualsSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTitleBarSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private class Wave3RecordingServerBridge(
    override val sessionId: String = "w3-session",
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot.capture()
) : RemoteServerSessionBridge {
    private var idSeq = 1
    val sentMessages = ArrayList<RemoteMessage>()
    val emittedEvents = ArrayList<RemoteEventMessage>()

    override fun allocateComponentId(prefix: String): String = "${prefix}_${idSeq++}"

    override fun send(message: RemoteMessage) {
        sentMessages.add(message)
    }

    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}

    override fun unregisterEventListener(componentId: String) {}

    override fun emitCreateComponent(
        componentId: String,
        kind: com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {
        sentMessages.add(
            RemoteCreateComponentMessage(
                componentId = componentId,
                kind = kind,
                classPrefix = classPrefix,
                htmlTag = htmlTag,
                initProps = initProps,
                extensionKey = extensionKey
            )
        )
    }

    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        sentMessages.add(RemoteExtensionCommandMessage(extensionKey, componentId, payload))
    }
}

private class Wave3DefaultProxyHandler : RemoteComponentProxyHandler {
    override val extensionKey: String = "wave3.proxy.test"
    val clientCommands = ArrayList<String>()
    val serviceCommands = ArrayList<String>()

    override fun supportsServerComponent(component: AbstractComponent): Boolean = false

    override fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>? = null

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
    ) {
        clientCommands.add("$componentId:${payload.decodeToString()}")
    }

    override fun handleClientServiceCommand(
        serviceId: String,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        serviceCommands.add("$serviceId:${payload.decodeToString()}")
    }
}

@JestSuite
val remoteCommonWave3CoverageSuite: JestSuiteNode = jestSuite("RemoteCommonWave3CoverageTest") {

    it("covers RemoteExtensionCommandMessage equality, RemoteFrameAccumulator capacity growth, and proxy handler defaults", timeoutMs = 15_000L) {
        val m1 = RemoteExtensionCommandMessage("extA", "cmp1", byteArrayOf(1, 2, 3))
        val m2 = RemoteExtensionCommandMessage("extA", "cmp1", byteArrayOf(1, 2, 3))
        val m3 = RemoteExtensionCommandMessage("extB", "cmp1", byteArrayOf(1, 2, 3))
        val m4 = RemoteExtensionCommandMessage("extA", "cmp2", byteArrayOf(1, 2, 3))
        val m5 = RemoteExtensionCommandMessage("extA", "cmp1", byteArrayOf(1, 2, 4))

        expect(m1 == m1).toBe(true)
        expect(m1 == m2).toBe(true)
        expect(m1.hashCode()).toBe(m2.hashCode())
        expect(m1 == m3).toBe(false)
        expect(m1 == m4).toBe(false)
        expect(m1 == m5).toBe(false)
        expect(m1.equals("other")).toBe(false)

        // Large payload > 4096 triggers RemoteFrameAccumulator.ensureCapacity growth
        val largeCmd = RemoteExtensionCommandMessage("extA", "cmpLarge", ByteArray(6000) { (it % 127).toByte() })
        val frame = com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec.encodeToFrame(largeCmd, 9L)
        val wire = RemoteFrameCodec.encodeLengthPrefixed(frame)
        val acc = RemoteFrameAccumulator()
        val decoded = acc.feed(wire)
        expect(decoded.size).toBe(1)

        // Default methods on RemoteComponentProxyHandler
        val handler = Wave3DefaultProxyHandler()
        val bridge = Wave3RecordingServerBridge()
        expect(handler.applyClientProps("c", Text("x"), emptyList(), RemoteUiClient(RemoteConnectConfig(RemoteTransportKind.IN_MEMORY)))).toBe(false)
        handler.handleServerExtensionCommand("c", byteArrayOf(1), bridge)
        handler.onServerSessionStarted(bridge)
        handler.onServerSessionClosed(bridge)
        val clientSession = RemoteUiClient(RemoteConnectConfig(RemoteTransportKind.IN_MEMORY))
        handler.onClientConnected(clientSession)
        handler.onClientDisconnected(clientSession)
    }

    it("covers RemoteStyleMapper.applyStyleMessage across all CSS/Bootstrap properties and Styled components", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val caps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.Swing,
            viewportWidth = 1024,
            viewportHeight = 768,
            titleCapabilities = TitleCapabilities(isSupported = true)
        )
        val factory = RemoteTestRecordingFactory(caps)
        GenericUI.initialize(factory)
        try {
            val visualSnap = RemoteStyledVisualsSnapshot(
                backgroundColorArgb = 0xFF223344.toInt(),
                textColorArgb = 0xFFFFFFFF.toInt(),
                borderColorArgb = 0xFF112233.toInt(),
                borderWidthPx = 2f,
                borderRadiusPx = 6f,
                opacity = 0.9f
            )
            val fullPayload = RemoteStylePayload(
                bootstrapType = BootstrapType.PRIMARY.name,
                bootstrapSize = BootstrapSize.LG.name,
                bootstrapOutline = true,
                bootstrapDisplay = DisplayMode.FLEX.name,
                bootstrapGap = SpacingScale.S3.name,
                bootstrapPadding = SpacingScale.S2.name,
                bootstrapMargin = SpacingScale.S1.name,
                bootstrapTextAlignment = TextAlignment.CENTER.name,
                widthPx = 200f,
                heightPx = 100f,
                minWidthPx = 50f,
                minHeightPx = 30f,
                maxWidthPx = 400f,
                maxHeightPx = 300f,
                paddingTopPx = 4f,
                paddingRightPx = 5f,
                paddingBottomPx = 6f,
                paddingLeftPx = 7f,
                marginTopPx = 8f,
                marginRightPx = 9f,
                marginBottomPx = 10f,
                marginLeftPx = 11f,
                gapPx = 12f,
                flexGrow = 1.5f,
                flexShrink = 0.5f,
                flexDirection = FlexDirection.ROW.name,
                flexWrap = FlexWrap.WRAP.name,
                justifyContent = JustifyContent.CENTER.name,
                alignItems = AlignItems.CENTER.name,
                alignSelf = AlignSelf.STRETCH.name,
                display = CssDisplay.FLEX.name,
                position = CssPosition.RELATIVE.name,
                overflowX = OverflowBehavior.AUTO.name,
                overflowY = OverflowBehavior.HIDDEN.name,
                opacity = 0.85f,
                zIndex = 5,
                backgroundColorArgb = 0xFF334455.toInt(),
                textColorArgb = 0xFFEEEEEE.toInt(),
                borderColorArgb = 0xFF111111.toInt(),
                borderWidthPx = 1.5f,
                borderRadiusPx = 8f,
                fontSizePx = 16f,
                fontWeightNumeric = 600,
                textAlign = TextAlignment.END.name,
                styledBaseVisuals = visualSnap,
                styledHoverVisuals = visualSnap,
                styledFocusVisuals = visualSnap,
                styledActiveVisuals = visualSnap,
                styledDisabledVisuals = visualSnap
            )
            val msg = RemoteUpdateStyleMessage(
                componentId = "cmp",
                customClasses = "cls-a cls-b",
                visible = true,
                enabled = true,
                tooltipText = "tip",
                attributes = mapOf("data-test" to "1"),
                stylePayload = fullPayload
            )

            val styledContainer = StyledContainer("sc").apply { ensureNativeImpl() }
            val styledComp = StyledComponent("scomp").apply { ensureNativeImpl() }
            val styledBtn = StyledButton("Go").apply { ensureNativeImpl() }
            val styledTf = StyledTextField(styledClassPrefix = "stf").apply { ensureNativeImpl() }

            RemoteStyleMapper.applyStyleMessage(styledContainer, msg)
            RemoteStyleMapper.applyStyleMessage(styledComp, msg)
            RemoteStyleMapper.applyStyleMessage(styledBtn, msg)
            RemoteStyleMapper.applyStyleMessage(styledTf, msg)

            // Also cover widthPercent & heightPercent branches
            RemoteStyleMapper.applyStyleMessage(
                styledContainer,
                RemoteUpdateStyleMessage(
                    componentId = "cmp2",
                    stylePayload = RemoteStylePayload(widthPercent = 50f, heightPercent = 75f)
                )
            )
            expect(styledBtn.tooltipText).toBe("tip")
            expect(styledBtn.style.zIndex).toBe(5)
            expect(styledBtn.style.fontWeightNumeric).toBe(600)
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
        }
    }

    it("covers RemoteContextMenu, RemoteLazyList, RemoteLazyGrid, RemoteTreeView, RemoteDockGroup, RemoteDockArea, RemoteSelect, RemoteRangeSlider, RemoteBottomNav, RemoteTextInput, RemoteSystemTray", timeoutMs = 15_000L) {
        val bridge = Wave3RecordingServerBridge()

        val anchor = RemoteContainerNativeImpl("anchor_1", "box", "div", bridge)
        val ctxMenu = RemoteContextMenuNativeImpl("ctx_1", bridge)
        ctxMenu.showAt(anchor, 15, 25)
        ctxMenu.hide()

        val lazyList = RemoteLazyListNativeImpl("ll_1", bridge)
        var listScrolled = false
        lazyList.setOrientation(Orientation.VERTICAL)
        lazyList.setEstimatedItemExtent(48f, 3)
        lazyList.notifyItemRangeChanged(2, 5)
        lazyList.scrollToIndex(4)
        lazyList.updateViewportMetrics(10f, 300f, 0, 5, 0f, 100f, 500f)
        lazyList.setOnViewportScrollChanged { _, _ -> listScrolled = true }
        lazyList.dispatchRemoteEvent(RemoteEventMessage("ll_1", RemoteEventKind.SCROLL, y = 20f, height = 200))
        lazyList.dispatchRemoteEvent(RemoteEventMessage("ll_1", RemoteEventKind.CLICK, stringValue = ""))
        expect(listScrolled).toBe(true)

        val lazyGrid = RemoteLazyGridNativeImpl("lg_1", bridge)
        var gridScrolled = false
        lazyGrid.setColumns(3)
        lazyGrid.setMinColumnWidthPx(120)
        lazyGrid.setEstimatedRowExtent(64f, 2)
        lazyGrid.setItemCount(2) { RemoteContainerNativeImpl("lg_item_$it", "", "div", bridge) }
        lazyGrid.scrollToIndex(1)
        lazyGrid.updateViewportMetrics(0f, 250f, 0, 3, 0f, 50f, 400f)
        lazyGrid.setOnViewportScrollChanged { _, _ -> gridScrolled = true }
        lazyGrid.dispatchRemoteEvent(RemoteEventMessage("lg_1", RemoteEventKind.SCROLL, y = 12f, height = 150))
        lazyGrid.dispatchRemoteEvent(RemoteEventMessage("lg_1", RemoteEventKind.CLICK, stringValue = ""))
        expect(gridScrolled).toBe(true)

        val tree = RemoteTreeViewNativeImpl("tv_1", bridge)
        val rootNode = TreeNode<Any?>(id = "n1", label = "Root")
        tree.setRootNodes(listOf(rootNode))
        var nodeSel = ""
        var nodeDbl = ""
        var pointerCtx = false
        var treeScroll = false
        tree.setOnNodeSelected { nodeSel = it.id }
        tree.setOnNodeDoubleClicked { nodeDbl = it.id }
        tree.setOnNodeContextMenu { _, _, _ -> }
        tree.setOnContextMenu { pointerCtx = true }
        tree.setOnViewportScrollChanged { _, _ -> treeScroll = true }
        tree.dispatchRemoteEvent(RemoteEventMessage("tv_1", RemoteEventKind.TREE_NODE_SELECTED, stringValue = "n1"))
        tree.dispatchRemoteEvent(RemoteEventMessage("tv_1", RemoteEventKind.TREE_NODE_DOUBLE_CLICKED, stringValue = "n1"))
        tree.dispatchRemoteEvent(RemoteEventMessage("tv_1", RemoteEventKind.CONTEXT_MENU, stringValue = "n1", x = 5f, y = 6f))
        tree.dispatchRemoteEvent(RemoteEventMessage("tv_1", RemoteEventKind.SCROLL, y = 10f, height = 100))
        tree.dispatchRemoteEvent(RemoteEventMessage("tv_1", RemoteEventKind.CLICK, stringValue = ""))
        expect(nodeSel).toBe("n1")
        expect(nodeDbl).toBe("n1")
        expect(pointerCtx).toBe(true)
        expect(treeScroll).toBe(true)

        val dockGroup = RemoteDockGroupNativeImpl("dg_1", bridge)
        dockGroup.setGroupMode(DockGroupMode.VERTICAL_SPLIT)
        expect(dockGroup.getGroupMode()).toBe(DockGroupMode.VERTICAL_SPLIT)
        dockGroup.setActivePanelIndex(2)
        expect(dockGroup.getActivePanelIndex()).toBe(2)

        val dockArea = RemoteDockAreaNativeImpl("da_1", bridge)
        dockArea.setPosition(DockPosition.LEFT)
        dockArea.setCollapsed(true)
        expect(dockArea.isCollapsed()).toBe(true)

        val sel = RemoteSelectNativeImpl("sel_1", bridge)
        var selected = ""
        sel.setOptions(listOf("a" to "Alpha", "b" to "Beta"))
        sel.setSelectedValue("a")
        expect(sel.getSelectedValue()).toBe("a")
        sel.setOnSelectionChanged { selected = it }
        sel.dispatchRemoteEvent(RemoteEventMessage("sel_1", RemoteEventKind.SELECTION_CHANGED, stringValue = "b"))
        sel.dispatchRemoteEvent(RemoteEventMessage("sel_1", RemoteEventKind.CLICK, stringValue = ""))
        expect(selected).toBe("b")

        val slider = RemoteRangeSliderNativeImpl("rs_1", bridge)
        var sliderVal = 0.0
        slider.setRange(0.0, 100.0, 5.0)
        slider.setValue(25.0)
        expect(slider.getValue()).toBe(25.0)
        slider.setOnValueChanged { sliderVal = it }
        slider.dispatchRemoteEvent(RemoteEventMessage("rs_1", RemoteEventKind.SLIDER_VALUE_CHANGED, doubleValue = 55.0))
        slider.dispatchRemoteEvent(RemoteEventMessage("rs_1", RemoteEventKind.CLICK, stringValue = ""))
        expect(sliderVal).toBe(55.0)

        val bnav = RemoteBottomNavigationBarNativeImpl("bn_1", bridge)
        var navId = ""
        bnav.setSelectedItemId("home")
        expect(bnav.getSelectedItemId()).toBe("home")
        bnav.setOnItemSelected { navId = it }
        bnav.dispatchRemoteEvent(RemoteEventMessage("bn_1", RemoteEventKind.BOTTOM_NAV_ITEM_SELECTED, stringValue = "settings"))
        bnav.dispatchRemoteEvent(RemoteEventMessage("bn_1", RemoteEventKind.CLICK, stringValue = ""))
        expect(navId).toBe("settings")

        val ti = RemoteTextInputNativeImpl("ti_1", "ti", false, bridge)
        var submitted = ""
        ti.setPlaceholder("ph")
        expect(ti.getPlaceholder()).toBe("ph")
        ti.setLabel("lbl")
        expect(ti.getLabel()).toBe("lbl")
        ti.setOnSubmit { submitted = it }
        ti.dispatchRemoteEvent(RemoteEventMessage("ti_1", RemoteEventKind.SUBMIT, stringValue = "done"))
        ti.dispatchRemoteEvent(RemoteEventMessage("ti_1", RemoteEventKind.CLICK, stringValue = ""))
        expect(submitted).toBe("done")
        expect(ti.getValue()).toBe("done")

        val tray = RemoteSystemTrayNativeImpl("RemoteTest")
        expect(tray.isSupported).toBe(false)
        expect(runCatching { tray.setIcon("a.png") }.exceptionOrNull() is SystemTrayUnsupportedException).toBe(true)
        expect(runCatching { tray.setMacosIcon("b.png") }.exceptionOrNull() is SystemTrayUnsupportedException).toBe(true)
        expect(runCatching { tray.setTooltip("tip") }.exceptionOrNull() is SystemTrayUnsupportedException).toBe(true)
        expect(runCatching { tray.setBadgeText("1") }.exceptionOrNull() is SystemTrayUnsupportedException).toBe(true)
        expect(runCatching { tray.setContextMenu(ctxMenu) }.exceptionOrNull() is SystemTrayUnsupportedException).toBe(true)
        expect(runCatching { tray.setOnTrayIconClicked { } }.exceptionOrNull() is SystemTrayUnsupportedException).toBe(true)
        tray.dispose()
    }

    it("covers RemoteConnectFragment, RemoteFragment auto-connect, RemoteUiClient extension commands, and connectivity", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val ep = "wave3-frag-ep"
        val caps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.Swing,
            viewportWidth = 1024,
            viewportHeight = 768,
            titleCapabilities = TitleCapabilities(
                isSupported = true,
                supportsCustomTitleBar = true,
                defaultControlsPlacement = TitleBarControlsPlacement.TRAILING
            )
        )
        val factory = RemoteTestRecordingFactory(caps)
        GenericUI.initialize(factory)

        val proxyHandler = Wave3DefaultProxyHandler()
        RemoteComponentRegistry.registerHandler(proxyHandler)

        try {
            var connectedCbCalled = false
            val server = RemoteUiServer(
                config = RemoteServerConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = ep,
                    serverName = "Wave3 Frag Server"
                )
            ) { session ->
                object : Fragment() {
                    init {
                        pageTitle = "Wave3 Remote Page"
                        addChild(VStack().apply {
                            addChild(Text("Hello Wave3"))
                        })
                    }

                    override fun onResume() {
                        super.onResume()
                        session.emitExtensionCommand(proxyHandler.extensionKey, "svc-1", "ping".encodeToByteArray())
                    }
                }
            }.start()

            val win = Window("Wave3 Host", Size(1024, 768))
            val host = FragmentHostFragment()
            val connectFrag = RemoteConnectFragment(
                initialConfig = RemoteConnectConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = ep
                ),
                onQuickLoopbackRequested = {
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.IN_MEMORY,
                        inMemoryEndpointName = ep
                    )
                },
                onConnected = { _, _ -> connectedCbCalled = true }
            )
            host.setRootFragment(connectFrag)
            win.setFragment(host)
            win.show(factory)

            try {
                // Exercise triggerConnectForTest & connectWithConfig
                connectFrag.triggerConnectForTest()
                var waited = 0
                while (waited < 100 && !connectedCbCalled) {
                    delay(20)
                    waited++
                }
                expect(connectedCbCalled).toBe(true)

                // Exercise RemoteFragment with auto connectConfig & fullscreen chrome handoff
                val autoFrag = RemoteFragment(
                    connectConfig = RemoteConnectConfig(
                        transport = RemoteTransportKind.IN_MEMORY,
                        inMemoryEndpointName = ep
                    ),
                    disconnectOnDestroy = true
                )
                host.pushFragment(autoFrag)
                waited = 0
                while (waited < 100 && autoFrag.remoteClient?.isConnected != true) {
                    delay(20)
                    waited++
                }
                val client = autoFrag.remoteClient!!
                expect(client.sessionId.isNotBlank()).toBe(true)
                client.reportConnectivity(true)
                client.reportConnectivity(false)
                client.onError = { }
                expect(client.activeRemoteStyleSheets.isEmpty()).toBe(true)
                expect(client.activeRemoteThemeMode).toBeNull()
                expect(client.activeRemoteThemeColorHex).toBeNull()

                // Re-attach same client & apply null chrome + fullscreen
                autoFrag.attachClient(client)
                autoFrag.applyRemoteChrome(
                    title = "FS Title",
                    windowIcon = null,
                    fullscreen = true,
                    cutoutMode = DisplayCutoutMode.DEFAULT,
                    titleBar = null,
                    menuBar = null,
                    navBar = null,
                    bottomNavigationBar = null
                )
                host.popBackStack()
            } finally {
                win.close()
                server.close()
                InMemoryRemoteTransportRegistry.clearForTests()
            }
        } finally {
            RemoteComponentRegistry.unregisterHandler(proxyHandler)
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
        }
    }
}
