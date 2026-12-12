@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.dock.DockArea
import com.nexustools.genericui.component.dock.DockGroup
import com.nexustools.genericui.component.dock.DockPanel
import com.nexustools.genericui.component.dock.DockWorkspace
import com.nexustools.genericui.component.dock.ToolPalette
import com.nexustools.genericui.component.document.BookContainer
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.lazy.LazyGrid
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.media.Image
import com.nexustools.genericui.component.navigation.BottomNavigationBar
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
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
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.dock.StudioWindowMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.remote.client.RemoteClientComponentFactory
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteApplicationNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteBaseContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteBaseNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDockWindowNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteImageNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.peer.RemoteWindowNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteCapabilitiesMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteExtensionCommandMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameAccumulator
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteGoodbyeMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloAckMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageType
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemotePropValueKind
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteStyledVisualsSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTitleBarSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdatePropsMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteWindowChromeMessage
import com.nexustools.genericui.ext.remote.server.RemoteClientSession
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CompiledStyleRule
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.theme.ThemeConfig
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.concurrent.atomics.AtomicInt

private class RecordingSessionBridge(
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot()
) : RemoteServerSessionBridge {
    private val seq = AtomicInt(1)
    override val sessionId: String = "rec-session"
    val sentMessages = mutableListOf<RemoteMessage>()
    val createdComponents = mutableListOf<RemoteCreateComponentMessage>()
    val listeners = linkedMapOf<String, (RemoteEventMessage) -> Unit>()
    val emittedExtensionCommands = mutableListOf<Triple<String, String, ByteArray>>()

    override fun allocateComponentId(prefix: String): String = "${prefix}_${seq.fetchAndAdd(1)}"

    override fun send(message: RemoteMessage) {
        sentMessages.add(message)
    }

    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {
        listeners[componentId] = listener
    }

    override fun unregisterEventListener(componentId: String) {
        listeners.remove(componentId)
    }

    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {
        createdComponents.add(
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
        emittedExtensionCommands.add(Triple(extensionKey, componentId, payload))
    }
}

private class RecordingClientSessionBridge : RemoteClientSessionBridge {
    val components = linkedMapOf<String, AbstractComponent>()
    val sentEvents = mutableListOf<RemoteEventMessage>()
    val sentCommands = mutableListOf<Triple<String, String, ByteArray>>()

    override fun findComponent(componentId: String): AbstractComponent? = components[componentId]

    override fun sendEvent(event: RemoteEventMessage) {
        sentEvents.add(event)
    }

    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        sentCommands.add(Triple(extensionKey, componentId, payload))
    }
}

private class FakeStyleSheet(
    override val name: String,
    override val rawCss: String,
    override val sourcePath: String = "/styles/$name.css"
) : PrecompiledStyleSheet {
    override val styleSheet: CssStyleSheet = CssStyleSheet(emptyList())
    override val compiledRules: List<CompiledStyleRule> = emptyList()
}

private class CustomWidget : AbstractComponent(htmlTag = "custom:widget") {
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
        factory.createExtensionNativeImpl(this) ?: factory.createContainer("custom", "custom:widget")
}

@JestSuite
val remotePeerAndProtocolCoverageSuite: JestSuiteNode = jestSuite("RemotePeerAndProtocolCoverageTest") {

    it("RemoteExtension install flag and full RemoteMessageCodec roundtrip across all message and prop types") {
        RemoteExtension.install()
        expect(RemoteExtension.isInstalled()).toBe(true)

        val allProps = listOf(
            RemotePropEntry.ofNull("pNull"),
            RemotePropEntry.ofString("pNullStr", null),
            RemotePropEntry.ofString("pStr", "hello"),
            RemotePropEntry.ofInt("pInt", 42),
            RemotePropEntry.ofLong("pLong", 9_000_000_000L),
            RemotePropEntry.ofFloat("pFloat", 1.5f),
            RemotePropEntry.ofDouble("pDouble", 3.14159),
            RemotePropEntry.ofBoolean("pBool", true),
            RemotePropEntry.ofBytes("pBytesNull", null),
            RemotePropEntry.ofBytes("pBytes", byteArrayOf(1, 2, 3, 4)),
            RemotePropEntry.ofStringList("pList", listOf("a", "b")),
            RemotePropEntry.ofStringPairs("pPairs", listOf("k1" to "v1", "k2" to "v2")),
            RemotePropEntry.ofStringTriples("pTriples", listOf(Triple("id1", "lbl1", "ico"), Triple("id2", "lbl2", null))),
            RemotePropEntry.ofFloatArray("pFloats", floatArrayOf(0.25f, 0.75f)),
            RemotePropEntry.ofStringMatrix("pMatrix", listOf(listOf("r1c1", "r1c2"), listOf("r2c1")))
        )
        // Verify equals / hashCode on RemotePropEntry including byte/float array equality
        val copyProps = allProps.map { it.copy() }
        expect(allProps == copyProps).toBe(true)
        expect(allProps.hashCode()).toBe(copyProps.hashCode())
        expect(RemotePropEntry.ofBytes("pBytes", byteArrayOf(1, 2, 3, 4)) == RemotePropEntry.ofBytes("pBytes", byteArrayOf(1, 2, 3, 5))).toBe(false)

        val messages: List<RemoteMessage> = listOf(
            RemoteHelloMessage(sessionToken = "tok", clientName = "cli", metadata = mapOf("k" to "v")),
            RemoteHelloAckMessage(accepted = false, serverName = "srv", sessionId = "s1", rejectionReason = "bad token"),
            RemoteCapabilitiesMessage(RemoteClientCapabilitiesSnapshot(backendTarget = BackendTarget.Gtk)),
            RemoteCreateComponentMessage(
                componentId = "c1",
                kind = RemoteComponentKind.EXTENSION,
                classPrefix = "cls",
                htmlTag = "div",
                extensionKey = "ext-1",
                initProps = allProps
            ),
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_TAB, parentId = "p1", childId = "c1", index = 2, extraId = "t1"),
            RemoteUpdatePropsMessage(componentId = "c1", props = allProps),
            RemoteUpdateStyleMessage(
                componentId = "c1",
                customClasses = "a b",
                visible = false,
                enabled = false,
                focusable = false,
                tooltipText = "tip",
                attributes = mapOf("data-x" to "1"),
                stylePayload = RemoteStylePayload(
                    widthPercent = 50f,
                    heightPercent = 80f,
                    styledBaseVisuals = RemoteStyledVisualsSnapshot(backgroundColorArgb = 0xFF112233.toInt())
                )
            ),
            RemoteEventMessage(
                componentId = "c1",
                eventKind = RemoteEventKind.WHEEL,
                stringValue = "val",
                boolValue = true,
                intValue = 7,
                doubleValue = 2.5,
                x = 10f,
                y = 20f,
                deltaX = 1f,
                deltaY = -2f,
                button = 1,
                key = "Enter",
                keyCode = 13,
                shiftKey = true,
                ctrlKey = true,
                altKey = false,
                metaKey = true,
                width = 800,
                height = 600
            ),
            RemoteWindowChromeMessage(
                windowId = "win1",
                title = "Win",
                windowIcon = "icon.png",
                fullscreen = true,
                cutoutMode = DisplayCutoutMode.DEFAULT,
                undecorated = true,
                alwaysOnTop = true,
                titleBar = RemoteTitleBarSnapshot(
                    embedMenuBar = true,
                    showWindowTitle = true,
                    showWindowIcon = true,
                    heightPx = 40,
                    leadingComponentIds = listOf("l1"),
                    centerComponentIds = listOf("c1"),
                    trailingComponentIds = listOf("r1")
                ),
                menuBarComponentId = "mb1",
                navBarComponentId = "nb1",
                bottomNavigationBarComponentId = "bnb1"
            ),
            RemoteExtensionCommandMessage("ext-1", "c1", byteArrayOf(9, 8, 7)),
            RemoteGoodbyeMessage(reason = "done", clean = true)
        )

        messages.forEachIndexed { idx, msg ->
            val frame = RemoteMessageCodec.encodeToFrame(msg, idx.toLong() + 1L)
            val wire = RemoteFrameCodec.encodeLengthPrefixed(frame)
            val single = RemoteFrameCodec.decodeLengthPrefixedSingle(wire)
            val decoded = RemoteMessageCodec.decodeFromFrame(single)
            expect(decoded.messageType).toBe(msg.messageType)
        }

        // Error branches in RemoteFrameCodec / RemoteFrameAccumulator / enums
        var badCodeThrown = false
        try {
            RemoteMessageType.fromCode(99)
        } catch (_: IllegalArgumentException) {
            badCodeThrown = true
        }
        expect(badCodeThrown).toBe(true)

        var badEventCodeThrown = false
        try {
            RemoteEventKind.fromCode(99)
        } catch (_: IllegalArgumentException) {
            badEventCodeThrown = true
        }
        expect(badEventCodeThrown).toBe(true)

        var badMagicThrown = false
        try {
            RemoteFrameCodec.decodeFrameBody(ByteArray(RemoteProtocolFrame.HEADER_SIZE_BYTES))
        } catch (_: IllegalArgumentException) {
            badMagicThrown = true
        }
        expect(badMagicThrown).toBe(true)

        val acc = RemoteFrameAccumulator()
        expect(acc.feed(ByteArray(0)).isEmpty()).toBe(true)
        var badLenThrown = false
        try {
            acc.feed(byteArrayOf(0, 0, 0, 2))
        } catch (_: IllegalArgumentException) {
            badLenThrown = true
        }
        expect(badLenThrown).toBe(true)
    }

    it("RemoteApplicationNativeImpl replicates stylesheets and tracks real offlineState from telemetry") {
        val session = RecordingSessionBridge()
        val app = RemoteApplicationNativeImpl(session)

        val sheet1 = FakeStyleSheet("main", ".btn { color: red; }", "/styles/main.css")
        val sheet2 = FakeStyleSheet("dark", ".btn { color: white; }", "/styles/dark.css")
        app.addStyleSheet(sheet1)
        app.addStyleSheet(sheet2)
        expect(app.activeStyleSheets().size).toBe(2)

        val addMsgs = session.sentMessages.filterIsInstance<RemoteUpdatePropsMessage>()
            .filter { it.componentId == RemoteApplicationNativeImpl.APP_COMPONENT_ID }
        expect(addMsgs.any { msg -> msg.props.any { it.key == "addStyleSheetPath" && it.stringValue == "/styles/main.css" } }).toBe(true)
        expect(addMsgs.any { msg -> msg.props.any { it.key == "addStyleSheetCss" && it.stringValue == ".btn { color: red; }" } }).toBe(true)

        app.removeStyleSheet(sheet1)
        expect(app.activeStyleSheets().size).toBe(1)
        expect(session.sentMessages.filterIsInstance<RemoteUpdatePropsMessage>().any { msg ->
            msg.props.any { it.key == "removeStyleSheetPath" && it.stringValue == "/styles/main.css" }
        }).toBe(true)

        val offlineChanges = mutableListOf<Boolean>()
        app.setOnOfflineChanged { offlineChanges.add(it) }
        expect(app.isOffline()).toBe(false)

        val listener = session.listeners[RemoteApplicationNativeImpl.APP_COMPONENT_ID]
        expect(listener).toBeNotNull()
        listener!!.invoke(
            RemoteEventMessage(
                componentId = RemoteApplicationNativeImpl.APP_COMPONENT_ID,
                eventKind = RemoteEventKind.EXTENSION_EVENT,
                stringValue = "connectivity",
                boolValue = true
            )
        )
        expect(app.isOffline()).toBe(true)
        expect(offlineChanges).toEqual(listOf(true))

        // Duplicate state does not refire listener; online=true clears offline
        listener.invoke(
            RemoteEventMessage(
                componentId = RemoteApplicationNativeImpl.APP_COMPONENT_ID,
                eventKind = RemoteEventKind.EXTENSION_EVENT,
                stringValue = "connectivity",
                boolValue = true
            )
        )
        expect(offlineChanges.size).toBe(1)

        listener.invoke(
            RemoteEventMessage(
                componentId = RemoteApplicationNativeImpl.APP_COMPONENT_ID,
                eventKind = RemoteEventKind.VALUE_CHANGED,
                stringValue = "online",
                boolValue = true
            )
        )
        expect(app.isOffline()).toBe(false)
        expect(offlineChanges).toEqual(listOf(true, false))

        app.setThemeMode(ThemeMode.DARK)
        expect(app.getThemeMode()).toBe(ThemeMode.DARK)
        app.setThemeColor("#336699")
        expect(app.getThemeColor()).toBe("#336699")
        app.setThemeConfig(ThemeConfig.DEFAULT)
        expect(app.getThemeConfig()).toBe(ThemeConfig.DEFAULT)
        var loopStarted = false
        app.runEventLoop { loopStarted = true }
        expect(loopStarted).toBe(true)

        app.dispose()
        expect(session.listeners.containsKey(RemoteApplicationNativeImpl.APP_COMPONENT_ID)).toBe(false)
        expect(app.activeStyleSheets().isEmpty()).toBe(true)
    }

    it("RemoteDockWindowNativeImpl emits ownerWindowId and RemoteImageNativeImpl encodes or fails fast") {
        val session = RecordingSessionBridge()
        val factory = RemoteNativeFactory(session)
        val win = factory.createWindow() as RemoteWindowNativeImpl
        val dockWin = factory.createDockWindow() as RemoteDockWindowNativeImpl

        dockWin.setTitle("Inspector")
        dockWin.setWindowBounds(com.nexustools.genericui.geometry.Rect(10, 20, 300, 400))
        dockWin.showDockWindow()
        dockWin.attachToOwnerWindow(win)
        dockWin.attachToOwnerWindow(null)
        dockWin.hideDockWindow()

        var dockCloseCount = 0
        dockWin.setOnDockWindowCloseRequested { dockCloseCount++ }
        dockWin.dispatchRemoteEvent(
            RemoteEventMessage(dockWin.componentId, RemoteEventKind.DOCK_WINDOW_CLOSE_REQUESTED)
        )
        expect(dockCloseCount).toBe(1)

        val ownerProps = session.sentMessages.filterIsInstance<RemoteUpdatePropsMessage>()
            .filter { it.componentId == dockWin.componentId }
            .flatMap { it.props }
            .filter { it.key == "ownerWindowId" }
        expect(ownerProps.size).toBe(2)
        expect(ownerProps[0].stringValue).toBe(win.componentId)
        expect(ownerProps[1].kind).toBe(RemotePropValueKind.NULL)

        // RemoteImageNativeImpl valid ImageBuffer -> PNG bytes roundtrip through RemoteClientComponentFactory
        val remoteImg = factory.createImage() as RemoteImageNativeImpl
        val buf = ImageBuffer(2, 2, PixelFormat.RGBA_8888).fill(RgbaColor(200, 100, 50, 255))
        remoteImg.setImageBuffer(buf)
        expect(remoteImg.getImageBuffer() === buf).toBe(true)

        val imgPropsMsg = session.sentMessages.filterIsInstance<RemoteUpdatePropsMessage>()
            .last { it.componentId == remoteImg.componentId }
        expect(imgPropsMsg.props.any { it.key == "imageBufferPng" && (it.bytesValue?.isNotEmpty() == true) }).toBe(true)

        val clientBridge = RecordingClientSessionBridge()
        val clientImg = RemoteClientComponentFactory.createComponent(
            RemoteCreateComponentMessage(remoteImg.componentId, RemoteComponentKind.IMAGE, "", "img"),
            clientBridge
        ) as Image
        RemoteClientComponentFactory.applyProps(remoteImg.componentId, clientImg, imgPropsMsg.props, clientBridge)
        expect(clientImg.imageBuffer).toBeNotNull()
        expect(clientImg.imageBuffer?.width).toBe(2)
        expect(clientImg.imageBuffer?.height).toBe(2)

        // Clear buffer with null
        remoteImg.setImageBuffer(null)
        expect(remoteImg.getImageBuffer()).toBeNull()

        // Corrupt buffer with insufficient backing bytes -> fail fast with UnsupportedBackendCapabilityException
        val corruptBuffer = ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(1))
        var threwUnsupported = false
        try {
            remoteImg.setImageBuffer(corruptBuffer)
        } catch (e: UnsupportedBackendCapabilityException) {
            threwUnsupported = e.capability.contains("setImageBuffer")
        }
        expect(threwUnsupported).toBe(true)
    }

    it("RemoteBaseNativeImpl, RemoteBaseContainerNativeImpl, RemoteWindowNativeImpl, and RemoteNativeFactory exercise all peers and events") {
        val session = RecordingSessionBridge(
            RemoteClientCapabilitiesSnapshot(backendTarget = BackendTarget.MacOS, supportsSystemMenuBar = true)
        )
        val factory = RemoteNativeFactory(session)

        // Instantiate every core peer via RemoteNativeFactory
        val peers: List<Disposable> = listOf(
            factory.createApplication(),
            factory.createWindow(),
            factory.createMenuBar(),
            factory.createMenu(),
            factory.createMenuItem(checkable = true, radio = false),
            factory.createContextMenu(),
            factory.createDockWorkspace(),
            factory.createDockArea(),
            factory.createDockGroup(),
            factory.createDockPanel(),
            factory.createDockWindow(),
            factory.createToolPalette(),
            factory.createContainer("box"),
            factory.createContainer("box2", "section"),
            factory.createStyledContainer("sbox", "div"),
            factory.createStyledComponent("scmp", "span"),
            factory.createBookContainer(),
            factory.createScrollView(),
            factory.createScrollView("article"),
            factory.createDivider(),
            factory.createText("p", "lead"),
            factory.createMarkdownView(),
            factory.createImage(),
            factory.createTable(),
            factory.createButton("btn"),
            factory.createStyledButton("sbtn"),
            factory.createDropdown(),
            factory.createTextInput(multiline = true),
            factory.createStyledTextInput(multiline = false, classPrefix = "sin"),
            factory.createSelect(),
            factory.createCheckbox(switchStyle = true, radioStyle = false),
            factory.createRangeSlider(),
            factory.createTab(closable = true),
            factory.createTabContainer(),
            factory.createNavbar(),
            factory.createBottomNavigationBar(),
            factory.createProgressBar(),
            factory.createSpinner(),
            factory.createPopover(),
            factory.createDialogWindow(),
            factory.createLazyList(),
            factory.createLazyGrid(),
            factory.createTreeView()
        )
        expect(peers.size).toBe(43)

        val cnt = peers.filterIsInstance<RemoteBaseContainerNativeImpl>().first { it.kind == RemoteComponentKind.CONTAINER }
        val btn = peers.filterIsInstance<RemoteBaseNativeImpl>().first { it.kind == RemoteComponentKind.BUTTON }
        cnt.addChildNative(btn, 0)
        expect(cnt.childrenIds).toEqual(listOf(btn.componentId))
        cnt.syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.HIDDEN)
        cnt.setScrollPosition(12, 34, smooth = true)
        expect(cnt.getScrollX()).toBe(12)
        expect(cnt.getScrollY()).toBe(34)

        var scrollObserved: Pair<Int, Int>? = null
        cnt.setOnScroll { sx, sy -> scrollObserved = sx to sy }
        cnt.dispatchRemoteEvent(RemoteEventMessage(cnt.componentId, RemoteEventKind.SCROLL, x = 50f, y = 75f))
        expect(scrollObserved).toEqual(50 to 75)
        cnt.removeChildNative(btn)
        expect(cnt.childrenIds.isEmpty()).toBe(true)
        cnt.addChildNative(btn, -1)
        cnt.clearChildrenNative()
        expect(cnt.childrenIds.isEmpty()).toBe(true)

        // Base styling, classes, tooltip, attributes, and input events
        btn.setClass("primary")
        btn.addClass("lg active")
        expect(btn.hasClass("lg")).toBe(true)
        btn.removeClass("active")
        expect(btn.hasClass("active")).toBe(false)
        btn.setVisible(false)
        expect(btn.isVisible()).toBe(false)
        btn.setEnabled(false)
        expect(btn.isEnabled()).toBe(false)
        btn.setFocusable(false)
        expect(btn.isFocusable()).toBe(false)
        btn.setHoveredState(true)
        expect(btn.isHoveredState()).toBe(true)
        btn.setFocusedState(true)
        expect(btn.isFocusedState()).toBe(true)
        btn.setActivePressedState(true)
        expect(btn.isActivePressedState()).toBe(true)
        btn.setTooltipText("Help")
        expect(btn.getTooltipText()).toBe("Help")
        btn.setAttribute("role", "button")
        btn.setAttribute("role", null)
        btn.applyComputedStyle(ComputedStyle(width = CssLength.px(120), opacity = 0.9f))
        btn.applyComponentStyle(
            ComponentStyle().apply {
                height = CssLength.px(44)
                backgroundColor = RgbaColor.BLUE
            }
        )
        btn.applyComponentBootstrap(ComponentBootstrap().apply { setType(BootstrapType.PRIMARY) })

        var clicks = 0
        var dblClicks = 0
        var lastWheel: WheelEvent? = null
        var lastKeyDown: KeyEvent? = null
        var lastKeyUp: KeyEvent? = null
        var lastPtrDown: PointerEvent? = null
        btn.setOnClick { clicks++ }
        btn.setOnDoubleClick { dblClicks++ }
        btn.setOnPointerDown { lastPtrDown = it }
        btn.setOnWheel { lastWheel = it }
        btn.setOnKeyDown { lastKeyDown = it }
        btn.setOnKeyUp { lastKeyUp = it }

        btn.dispatchRemoteEvent(RemoteEventMessage(btn.componentId, RemoteEventKind.CLICK))
        btn.dispatchRemoteEvent(RemoteEventMessage(btn.componentId, RemoteEventKind.DOUBLE_CLICK))
        btn.dispatchRemoteEvent(RemoteEventMessage(btn.componentId, RemoteEventKind.POINTER_DOWN, x = 5f, y = 6f, button = 1))
        btn.dispatchRemoteEvent(RemoteEventMessage(btn.componentId, RemoteEventKind.WHEEL, deltaX = 1f, deltaY = 2f))
        btn.dispatchRemoteEvent(RemoteEventMessage(btn.componentId, RemoteEventKind.KEY_DOWN, key = "A", keyCode = 65))
        btn.dispatchRemoteEvent(RemoteEventMessage(btn.componentId, RemoteEventKind.KEY_UP, key = "A", keyCode = 65))
        expect(clicks).toBe(1)
        expect(dblClicks).toBe(1)
        expect(lastPtrDown?.x).toBe(5f)
        expect(lastWheel?.deltaY).toBe(2f)
        expect(lastKeyDown?.key).toBe("A")
        expect(lastKeyUp?.keyCode).toBe(65)

        // RemoteWindowNativeImpl properties & events
        val win = peers.filterIsInstance<RemoteWindowNativeImpl>().first()
        win.setWindowPosition(10, 20)
        expect(win.hasExplicitWindowPosition()).toBe(true)
        win.setMinWindowSize(Size(200, 150))
        expect(win.getMinWindowSize()).toEqual(Size(200, 150))
        win.setAspectRatio(16.0 / 9.0)
        expect(win.getAspectRatio()).toBe(16.0 / 9.0)
        win.setAlwaysOnTop(true)
        expect(win.isAlwaysOnTop()).toBe(true)
        win.setWindowState(WindowState.MAXIMIZED)
        expect(win.getWindowState()).toBe(WindowState.MAXIMIZED)
        win.setUndecorated(true)
        expect(win.isUndecorated()).toBe(true)
        win.setFullscreenElement(btn, DisplayCutoutMode.SHORT_EDGES)
        expect(win.getFullscreenElement() === btn).toBe(true)

        var resizedTo: Size? = null
        var focusChangedTo: Boolean? = null
        var closeRequested = false
        win.setOnWindowResize { resizedTo = Size(it.widthPx, it.heightPx) }
        win.setOnWindowFocusChanged { focusChangedTo = it }
        win.setOnWindowCloseRequested { closeRequested = true; true }
        win.dispatchRemoteEvent(RemoteEventMessage(win.componentId, RemoteEventKind.WINDOW_RESIZE, width = 1024, height = 768))
        win.dispatchRemoteEvent(RemoteEventMessage(win.componentId, RemoteEventKind.WINDOW_STATE_CHANGED, stringValue = "MINIMIZED"))
        win.dispatchRemoteEvent(RemoteEventMessage(win.componentId, RemoteEventKind.WINDOW_FOCUS_CHANGED, boolValue = true))
        win.dispatchRemoteEvent(RemoteEventMessage(win.componentId, RemoteEventKind.WINDOW_CLOSE_REQUESTED))
        expect(resizedTo).toEqual(Size(1024, 768))
        expect(win.getWindowState()).toBe(WindowState.MINIMIZED)
        expect(focusChangedTo).toBe(true)
        expect(closeRequested).toBe(true)
        btn.dispose()
    }

    it("RemoteClientComponentFactory realizes all component kinds, applies all props/tree mutations, and RemoteStyleMapper maps visuals") {
        val bridge = RecordingClientSessionBridge()

        val createdMap = linkedMapOf<String, AbstractComponent>()
        for (kind in RemoteComponentKind.entries) {
            val id = "id_${kind.name}"
            val comp = RemoteClientComponentFactory.createComponent(
                RemoteCreateComponentMessage(
                    componentId = id,
                    kind = kind,
                    classPrefix = kind.name.lowercase(),
                    htmlTag = if (kind == RemoteComponentKind.TEXT) "p" else "div"
                ),
                bridge
            )
            if (kind == RemoteComponentKind.WINDOW) {
                expect(comp).toBeNull()
            } else {
                expect(comp).toBeNotNull()
                createdMap[id] = comp!!
            }
        }

        // Apply props across diverse widget types
        val md = createdMap["id_MARKDOWN_VIEW"] as MarkdownView
        RemoteClientComponentFactory.applyProps("id_MARKDOWN_VIEW", md, listOf(RemotePropEntry.ofString("markdown", "# Title")), bridge)
        expect(md.markdown).toBe("# Title")

        val tbl = createdMap["id_TABLE"] as Table
        RemoteClientComponentFactory.applyProps(
            "id_TABLE",
            tbl,
            listOf(
                RemotePropEntry.ofStringList("headers", listOf("Name", "Role")),
                RemotePropEntry.ofStringMatrix("rows", listOf(listOf("Alice", "Admin"))),
                RemotePropEntry.ofBoolean("striped", true),
                RemotePropEntry.ofBoolean("hoverable", true),
                RemotePropEntry.ofFloatArray("columnWeights", floatArrayOf(1f, 2f))
            ),
            bridge
        )
        expect(tbl.isStriped).toBe(true)

        val dd = createdMap["id_DROPDOWN"] as DropdownButton
        RemoteClientComponentFactory.applyProps(
            "id_DROPDOWN",
            dd,
            listOf(RemotePropEntry.ofString("label", "Actions"), RemotePropEntry.ofStringPairs("items", listOf("k" to "Run"))),
            bridge
        )
        dd.onItemSelected?.invoke("k")
        expect(bridge.sentEvents.any { it.eventKind == RemoteEventKind.DROPDOWN_ITEM_SELECTED && it.stringValue == "k" }).toBe(true)

        val sel = createdMap["id_SELECT"] as Select
        RemoteClientComponentFactory.applyProps(
            "id_SELECT",
            sel,
            listOf(RemotePropEntry.ofStringPairs("options", listOf("a" to "Alpha")), RemotePropEntry.ofString("selectedValue", "a")),
            bridge
        )
        expect(sel.selectedValue).toBe("a")

        val slider = createdMap["id_RANGE_SLIDER"] as RangeSlider
        RemoteClientComponentFactory.applyProps("id_RANGE_SLIDER", slider, listOf(RemotePropEntry.ofDouble("value", 0.5)), bridge)
        expect(slider.value).toBe(0.5)

        val prog = createdMap["id_PROGRESS_BAR"] as ProgressBar
        RemoteClientComponentFactory.applyProps(
            "id_PROGRESS_BAR",
            prog,
            listOf(
                RemotePropEntry.ofFloat("progress", 0.4f),
                RemotePropEntry.ofBoolean("indeterminate", true),
                RemotePropEntry.ofBoolean("busy", true),
                RemotePropEntry.ofString("label", "Loading")
            ),
            bridge
        )
        expect(prog.isIndeterminate).toBe(true)
        expect(prog.isBusy).toBe(true)

        val spin = createdMap["id_SPINNER"] as Spinner
        RemoteClientComponentFactory.applyProps(
            "id_SPINNER",
            spin,
            listOf(RemotePropEntry.ofBoolean("growStyle", true), RemotePropEntry.ofString("label", "Wait")),
            bridge
        )
        expect(spin.growStyle).toBe(true)

        val bnav = createdMap["id_BOTTOM_NAVIGATION_BAR"] as BottomNavigationBar
        RemoteClientComponentFactory.applyProps(
            "id_BOTTOM_NAVIGATION_BAR",
            bnav,
            listOf(
                RemotePropEntry.ofStringTriples("items", listOf(Triple("home", "Home", "ico"))),
                RemotePropEntry.ofString("selectedItemId", "home")
            ),
            bridge
        )
        bnav.onItemSelected?.invoke("home")
        expect(bridge.sentEvents.any { it.eventKind == RemoteEventKind.BOTTOM_NAV_ITEM_SELECTED && it.stringValue == "home" }).toBe(true)

        val tab = createdMap["id_TAB"] as Tab
        RemoteClientComponentFactory.applyProps(
            "id_TAB",
            tab,
            listOf(
                RemotePropEntry.ofString("title", "Tab 1"),
                RemotePropEntry.ofBoolean("closable", true),
                RemotePropEntry.ofBoolean("dirty", true),
                RemotePropEntry.ofInt("iconSizePx", 16),
                RemotePropEntry.ofString("iconPlacement", TabIconPlacement.START.name),
                RemotePropEntry.ofBoolean("tintToTheme", true)
            ),
            bridge
        )
        expect(tab.title).toBe("Tab 1")
        expect(tab.isDirty).toBe(true)

        val tabContainer = createdMap["id_TAB_CONTAINER"] as TabContainer
        RemoteClientComponentFactory.applyProps(
            "id_TAB_CONTAINER",
            tabContainer,
            listOf(
                RemotePropEntry.ofString("tabPosition", TabPosition.TOP.name),
                RemotePropEntry.ofString("tabBarStyle", TabBarStyle.PILLS.name)
            ),
            bridge
        )
        val tabChild = createdMap["id_TEXT"] as Text
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_TAB, parentId = "id_TAB_CONTAINER", childId = "id_TEXT", extraId = "id_TAB"),
            createdMap
        ) {}
        expect(tabContainer.tabs.size).toBe(1)

        val tree = createdMap["id_TREE_VIEW"] as TreeView<*>
        RemoteClientComponentFactory.applyProps(
            "id_TREE_VIEW",
            tree,
            listOf(
                RemotePropEntry.ofStringTriples(
                    "treeNodes",
                    listOf(Triple("n1", "Root", "|1|"), Triple("n2", "Child", "n1|0|ico"))
                ),
                RemotePropEntry.ofString("selectedNodeId", "n2")
            ),
            bridge
        )
        expect(tree.selectedNodeId).toBe("n2")

        val palette = createdMap["id_TOOL_PALETTE"] as ToolPalette
        RemoteClientComponentFactory.applyProps(
            "id_TOOL_PALETTE",
            palette,
            listOf(
                RemotePropEntry.ofInt("columns", 2),
                RemotePropEntry.ofStringTriples("tools", listOf(Triple("pen", "Pen", "pen.svg"))),
                RemotePropEntry.ofString("activeToolId", "pen"),
                RemotePropEntry.ofInt("foregroundColorArgb", 0xFF000000.toInt()),
                RemotePropEntry.ofInt("backgroundColorArgb", 0xFFFFFFFF.toInt())
            ),
            bridge
        )
        expect(palette.activeToolId).toBe("pen")

        val dockPanel = createdMap["id_DOCK_PANEL"] as DockPanel
        RemoteClientComponentFactory.applyProps(
            "id_DOCK_PANEL",
            dockPanel,
            listOf(
                RemotePropEntry.ofString("title", "Layers"),
                RemotePropEntry.ofBoolean("collapsed", true),
                RemotePropEntry.ofStringTriples("headerActions", listOf(Triple("add", "Add", null)))
            ),
            bridge
        )
        expect(dockPanel.title).toBe("Layers")
        expect(dockPanel.isCollapsed).toBe(true)

        val dockWinContainer = createdMap["id_DOCK_WINDOW"] as Container
        RemoteClientComponentFactory.applyProps(
            "id_DOCK_WINDOW",
            dockWinContainer,
            listOf(RemotePropEntry.ofString("ownerWindowId", "win_99")),
            bridge
        )
        expect(dockWinContainer.getAttribute("data-owner-window-id")).toBe("win_99")

        // RemoteStyleMapper full style payload application
        val styledBtn = createdMap["id_STYLED_BUTTON"] as StyledButton
        val payload = RemoteStyleMapper.mergeComputed(
            base = RemoteStyleMapper.mergeBootstrap(
                null,
                ComponentBootstrap().apply {
                    setType(BootstrapType.SUCCESS)
                    setSize(BootstrapSize.LG)
                    setOutline(true)
                    setDisplay(DisplayMode.FLEX)
                    setGap(SpacingScale.S2)
                    setPadding(SpacingScale.S3)
                    setMargin(SpacingScale.S1)
                    setTextAlignment(TextAlignment.CENTER)
                }
            ),
            style = ComputedStyle(
                width = CssLength.px(200),
                height = CssLength.px(48),
                display = CssDisplay.FLEX,
                position = CssPosition.RELATIVE,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.CENTER,
                alignItems = AlignItems.CENTER,
                alignSelf = AlignSelf.STRETCH,
                borderWidth = CssEdgeLengths(CssLength.px(1)),
                opacity = 0.95f,
                zIndex = 5
            )
        ).copy(
            styledBaseVisuals = RemoteStyleMapper.toVisualSnapshot(
                StyledVisualSpec(
                    backgroundColor = RgbaColor.BLUE,
                    textColor = RgbaColor.WHITE,
                    borderStyle = CssBorderStyle.SOLID
                )
            )
        )
        RemoteClientComponentFactory.applyStyle(
            styledBtn,
            RemoteUpdateStyleMessage(
                componentId = "id_STYLED_BUTTON",
                customClasses = "custom-cls",
                visible = true,
                enabled = true,
                tooltipText = "Save",
                attributes = mapOf("data-test" to "1"),
                stylePayload = payload
            )
        )
        expect(styledBtn.hasClass("custom-cls")).toBe(true)
        expect(styledBtn.tooltipText).toBe("Save")
        expect(styledBtn.style.zIndex).toBe(5)
    }

    it("RemoteComponentRegistry and RemoteUiClient/RemoteClientSession handle __app__ stylesheets, connectivity telemetry, and extension commands", timeoutMs = 10000L) {
        RemoteComponentRegistry.clearForTests()
        var serverCmdPayload: ByteArray? = null
        var clientCmdPayload: ByteArray? = null
        var appliedCustomProps: List<RemotePropEntry> = emptyList()
        var serverStarted = false
        var serverClosed = false
        var clientConnected = false
        var clientDisconnected = false

        val handler = object : RemoteComponentProxyHandler {
            override val extensionKey: String = "custom-ext"
            override fun supportsServerComponent(component: AbstractComponent): Boolean = component is CustomWidget
            override fun createServerNativeImpl(
                component: AbstractComponent,
                session: RemoteServerSessionBridge
            ): NativeImpl<*> = RemoteBaseNativeImpl(
                componentId = session.allocateComponentId("cust"),
                kind = RemoteComponentKind.EXTENSION,
                componentClassPrefix = "custom",
                htmlTag = "custom:widget",
                session = session,
                extensionKey = extensionKey
            )

            override fun createClientComponent(
                componentId: String,
                classPrefix: String,
                htmlTag: String,
                initProps: List<RemotePropEntry>,
                session: RemoteClientSessionBridge
            ): AbstractComponent = CustomWidget()

            override fun handleServerExtensionCommand(
                componentId: String,
                payload: ByteArray,
                session: RemoteServerSessionBridge
            ) {
                serverCmdPayload = payload
                session.emitExtensionCommand(extensionKey, componentId, byteArrayOf(42))
            }

            override fun handleClientExtensionCommand(
                componentId: String,
                component: AbstractComponent,
                payload: ByteArray,
                session: RemoteClientSessionBridge
            ) {
                clientCmdPayload = payload
            }

            override fun applyClientProps(
                componentId: String,
                component: AbstractComponent,
                props: List<RemotePropEntry>,
                session: RemoteClientSessionBridge
            ): Boolean {
                if (component !is CustomWidget) return false
                appliedCustomProps = props
                return true
            }

            override fun onServerSessionStarted(session: RemoteServerSessionBridge) {
                serverStarted = true
            }

            override fun onServerSessionClosed(session: RemoteServerSessionBridge) {
                serverClosed = true
            }

            override fun onClientConnected(session: RemoteClientSessionBridge) {
                clientConnected = true
            }

            override fun onClientDisconnected(session: RemoteClientSessionBridge) {
                clientDisconnected = true
            }
        }
        RemoteComponentRegistry.registerHandler(handler)
        expect(RemoteComponentRegistry.registeredExtensionKeys()).toEqual(setOf("custom-ext"))

        var activeSession: RemoteClientSession? = null
        val server = RemoteUiServer(
            RemoteServerConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "app-sync-ep")
        ) { session ->
            activeSession = session
            object : com.nexustools.genericui.component.fragment.Fragment() {
                init {
                    addChild(CustomWidget())
                }
            }
        }.start()

        val client = RemoteUiClient(
            RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "app-sync-ep")
        ).connect()

        try {
            expect(serverStarted).toBe(true)
            expect(clientConnected).toBe(true)
            val sess = activeSession!!
            val appPeer = sess.remoteFactory.createApplication() as RemoteApplicationNativeImpl
            appPeer.addStyleSheet(FakeStyleSheet("app-theme", "body { margin: 0; }", "/styles/app-theme.css"))
            appPeer.setThemeMode(ThemeMode.DARK)
            appPeer.setThemeColor("#123456")
            appPeer.setSystemApplicationMenu(null, "RemoteApp")

            expect(client.activeRemoteStyleSheets["/styles/app-theme.css"]).toBe("body { margin: 0; }")
            expect(client.activeRemoteThemeMode).toBe(ThemeMode.DARK)
            expect(client.activeRemoteThemeColorHex).toBe("#123456")

            appPeer.removeStyleSheet(FakeStyleSheet("app-theme", "", "/styles/app-theme.css"))
            expect(client.activeRemoteStyleSheets.containsKey("/styles/app-theme.css")).toBe(false)

            client.reportConnectivity(true)
            expect(appPeer.isOffline()).toBe(true)
            client.reportConnectivity(false)
            expect(appPeer.isOffline()).toBe(false)

            val customEntry = client.snapshotComponents().entries.first { it.value is CustomWidget }
            RemoteClientComponentFactory.applyProps(
                customEntry.key,
                customEntry.value,
                listOf(RemotePropEntry.ofString("customAttr", "customVal")),
                client
            )
            expect(appliedCustomProps.single().key).toBe("customAttr")
            expect(appliedCustomProps.single().stringValue).toBe("customVal")

            client.sendExtensionCommand("custom-ext", customEntry.key, byteArrayOf(1, 2, 3))
            expect(serverCmdPayload?.toList()).toEqual(listOf<Byte>(1, 2, 3))
            expect(clientCmdPayload?.toList()).toEqual(listOf<Byte>(42))
            appPeer.dispose()
        } finally {
            client.close()
            server.close()
            RemoteComponentRegistry.unregisterByKey("custom-ext")
            RemoteComponentRegistry.clearForTests()
        }
        expect(serverClosed).toBe(true)
        expect(clientDisconnected).toBe(true)
    }
}
