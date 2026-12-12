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
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.lazy.LazyGrid
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.media.Image
import com.nexustools.genericui.component.navigation.BottomNavigationBar
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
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
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.remote.client.RemoteClientComponentFactory
import com.nexustools.genericui.ext.remote.client.RemoteConnectFragment
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteApplicationNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDockAreaNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDockWorkspaceNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteImageNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteMenuNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.peer.RemotePopoverNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.peer.RemoteTabContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTabNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteWindowNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteExtensionCommandMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageType
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteStyledVisualsSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTitleBarSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteWindowChromeMessage
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportPair
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Point
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.theme.ThemeConfig
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlin.concurrent.atomics.AtomicInt

private class RdcClientSessionBridge : RemoteClientSessionBridge {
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

private class RdcServerSessionBridge(
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot()
) : RemoteServerSessionBridge {
    private val seq = AtomicInt(1)
    override val sessionId: String = "rdc-server"
    val sent = mutableListOf<RemoteMessage>()
    val listeners = linkedMapOf<String, (RemoteEventMessage) -> Unit>()

    override fun allocateComponentId(prefix: String): String = "${prefix}_${seq.fetchAndAdd(1)}"
    override fun send(message: RemoteMessage) { sent.add(message) }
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
        sent.add(RemoteCreateComponentMessage(componentId, kind, classPrefix, htmlTag, extensionKey, initProps))
    }
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        sent.add(RemoteExtensionCommandMessage(extensionKey, componentId, payload))
    }
}

private class RdcTestExtensionHandler : RemoteComponentProxyHandler {
    override val extensionKey: String = "rdc-ext"
    var serverSupportedCount = 0
    var clientCommandPayload: ByteArray? = null
    var serverCommandPayload: ByteArray? = null
    var serviceCommandPayload: ByteArray? = null
    var connectedCount = 0
    var disconnectedCount = 0
    var serverStartedCount = 0
    var serverClosedCount = 0

    override fun supportsServerComponent(component: AbstractComponent): Boolean {
        serverSupportedCount++
        return component.getAttribute("data-rdc-ext") == "true"
    }
    override fun createServerNativeImpl(component: AbstractComponent, session: RemoteServerSessionBridge): NativeImpl<*>? =
        RemoteContainerNativeImpl(
            componentId = session.allocateComponentId("ext"),
            classPrefix = "ext",
            htmlTag = "div",
            session = session
        )
    override fun createClientComponent(
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent = Container("rdc-ext-client")
    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        clientCommandPayload = payload
    }
    override fun applyClientProps(
        componentId: String,
        component: AbstractComponent,
        props: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): Boolean = props.any { it.key == "rdcHandled" }
    override fun handleServerExtensionCommand(componentId: String, payload: ByteArray, session: RemoteServerSessionBridge) {
        serverCommandPayload = payload
    }
    override fun handleClientServiceCommand(serviceId: String, payload: ByteArray, session: RemoteClientSessionBridge) {
        serviceCommandPayload = payload
    }
    override fun onClientConnected(session: RemoteClientSessionBridge) { connectedCount++ }
    override fun onClientDisconnected(session: RemoteClientSessionBridge) { disconnectedCount++ }
    override fun onServerSessionStarted(session: RemoteServerSessionBridge) { serverStartedCount++ }
    override fun onServerSessionClosed(session: RemoteServerSessionBridge) { serverClosedCount++ }
}

@JestSuite
val remoteDeepCoverageSuite: JestSuiteNode = jestSuite("RemoteDeepCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        InMemoryRemoteTransportRegistry.clearForTests()
    }

    afterEach {
        InMemoryRemoteTransportRegistry.clearForTests()
        RemoteComponentRegistry.unregisterByKey("rdc-ext")
        val prev = savedFactory
        if (prev != null) {
            GenericUI.initialize(prev)
        } else {
            GenericUI.activeFactory = null
        }
    }

    it("covers RemoteClientComponentFactory instantiation, callbacks, all props, and all tree mutations") {
        val session = RdcClientSessionBridge()
        val extHandler = RdcTestExtensionHandler()
        RemoteComponentRegistry.registerHandler(extHandler)

        expect(
            RemoteClientComponentFactory.createComponent(
                RemoteCreateComponentMessage("win_1", RemoteComponentKind.WINDOW, "window", "genericui:window"),
                session
            )
        ).toBeNull()

        // Create every single RemoteComponentKind
        val createdByKind = linkedMapOf<RemoteComponentKind, AbstractComponent>()
        for ((idx, kind) in RemoteComponentKind.entries.withIndex()) {
            if (kind == RemoteComponentKind.WINDOW) continue
            val extKey = if (kind == RemoteComponentKind.EXTENSION) "rdc-ext" else null
            val initProps = when (kind) {
                RemoteComponentKind.MENU_ITEM -> listOf(RemotePropEntry.ofBoolean("checkable", true))
                RemoteComponentKind.TEXT_INPUT,
                RemoteComponentKind.STYLED_TEXT_INPUT -> listOf(
                    RemotePropEntry.ofBoolean("multiline", true),
                    RemotePropEntry.ofBoolean("passwordMode", true)
                )
                RemoteComponentKind.CHECKBOX -> listOf(
                    RemotePropEntry.ofBoolean("switchStyle", true),
                    RemotePropEntry.ofBoolean("radioStyle", false)
                )
                else -> emptyList()
            }
            val msg = RemoteCreateComponentMessage(
                componentId = "c_$idx",
                kind = kind,
                classPrefix = "",
                htmlTag = if (kind == RemoteComponentKind.TEXT) "p" else "",
                extensionKey = extKey,
                initProps = initProps
            )
            val comp = RemoteClientComponentFactory.createComponent(msg, session)
            expect(comp).toBeNotNull()
            if (comp != null) {
                createdByKind[kind] = comp
                session.components[msg.componentId] = comp
            }
        }

        // Extension fallback branches (null key and unknown key)
        expect(
            RemoteClientComponentFactory.createComponent(
                RemoteCreateComponentMessage("ext_null", RemoteComponentKind.EXTENSION, "", "", extensionKey = null),
                session
            )
        ).toBeNotNull()
        expect(
            RemoteClientComponentFactory.createComponent(
                RemoteCreateComponentMessage("ext_miss", RemoteComponentKind.EXTENSION, "my-ext", "", extensionKey = "unknown-ext"),
                session
            )
        ).toBeNotNull()

        // Fire all component callbacks wired by RemoteClientComponentFactory
        (createdByKind[RemoteComponentKind.MENU_ITEM] as MenuItem).onClick?.invoke()
        (createdByKind[RemoteComponentKind.DOCK_PANEL] as DockPanel).onCollapsedChanged?.invoke(true)
        (createdByKind[RemoteComponentKind.TOOL_PALETTE] as ToolPalette).onToolSelected?.invoke("pen")
        (createdByKind[RemoteComponentKind.DROPDOWN] as DropdownButton).onItemSelected?.invoke("opt1")
        (createdByKind[RemoteComponentKind.TAB] as Tab).onCloseRequested?.invoke()
        val tabContainer = createdByKind[RemoteComponentKind.TAB_CONTAINER] as TabContainer
        val bodyForTab = createdByKind[RemoteComponentKind.TEXT]!!
        tabContainer.addTab("First", bodyForTab)
        tabContainer.onTabSelected?.invoke(0)
        tabContainer.onTabCloseRequested?.invoke(tabContainer.tabs.first())
        (createdByKind[RemoteComponentKind.BOTTOM_NAVIGATION_BAR] as BottomNavigationBar).onItemSelected?.invoke("home")
        (createdByKind[RemoteComponentKind.DIALOG_WINDOW] as DialogWindow).onCloseHandler?.invoke()
        @Suppress("UNCHECKED_CAST")
        val treeView = createdByKind[RemoteComponentKind.TREE_VIEW] as TreeView<Any?>
        val sampleNode = TreeNode<Any?>("n1", "Node 1")
        treeView.onNodeSelected?.invoke(sampleNode)
        treeView.onNodeDoubleClicked?.invoke(sampleNode)
        val tf = createdByKind[RemoteComponentKind.TEXT_INPUT] as TextField
        tf.onClick?.invoke()
        tf.onDoubleClick?.invoke()
        tf.onValueChanged?.invoke("hello")
        tf.onSubmit?.invoke("hello")
        (createdByKind[RemoteComponentKind.CHECKBOX] as CheckBox).onCheckedChanged?.invoke(true)
        (createdByKind[RemoteComponentKind.SELECT] as Select).onSelectionChanged?.invoke("s1")
        (createdByKind[RemoteComponentKind.RANGE_SLIDER] as RangeSlider).onValueChanged?.invoke(0.75)

        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.PANEL_COLLAPSED_CHANGED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.TOOL_SELECTED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.DROPDOWN_ITEM_SELECTED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.TAB_CLOSE_CLICKED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.TAB_SELECTED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.TAB_CLOSE_REQUESTED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.BOTTOM_NAV_ITEM_SELECTED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.DIALOG_CLOSED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.TREE_NODE_SELECTED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.TREE_NODE_DOUBLE_CLICKED }).toBe(true)
        expect(session.sentEvents.any { it.eventKind == RemoteEventKind.SLIDER_VALUE_CHANGED }).toBe(true)

        // Apply every prop key across all widget types
        val pngBytes = LibPngCodec.encode(ImageBuffer(2, 2, PixelFormat.RGBA_8888).fill(RgbaColor.RED))
        RemoteClientComponentFactory.applyProps(
            "t",
            createdByKind[RemoteComponentKind.TEXT]!!,
            listOf(RemotePropEntry.ofString("text", "Hello"), RemotePropEntry.ofInt("maxLines", 2), RemotePropEntry.ofNull("maxLines")),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "md",
            createdByKind[RemoteComponentKind.MARKDOWN_VIEW]!!,
            listOf(RemotePropEntry.ofString("markdown", "# MD")),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "img",
            createdByKind[RemoteComponentKind.IMAGE]!!,
            listOf(
                RemotePropEntry.ofString("sourceUrl", "https://ex/a.png"),
                RemotePropEntry.ofBytes("imageBufferPng", pngBytes),
                RemotePropEntry.ofNull("imageBufferPng"),
                RemotePropEntry.ofString("placeholderUrl", "p.png"),
                RemotePropEntry.ofString("fallbackText", "Img"),
                RemotePropEntry.ofString("objectFit", ObjectFit.COVER.name),
                RemotePropEntry.ofBoolean("antialiasing", false),
                RemotePropEntry.ofInt("tintColorArgb", RgbaColor.BLUE.toArgbInt()),
                RemotePropEntry.ofNull("tintColorArgb"),
                RemotePropEntry.ofString("tintMode", ImageTintMode.SRC_IN.name)
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "tbl",
            createdByKind[RemoteComponentKind.TABLE]!!,
            listOf(
                RemotePropEntry.ofStringList("headers", listOf("A", "B")),
                RemotePropEntry.ofStringMatrix("rows", listOf(listOf("1", "2"))),
                RemotePropEntry.ofBoolean("striped", true),
                RemotePropEntry.ofBoolean("hoverable", true),
                RemotePropEntry.ofFloatArray("columnWeights", floatArrayOf(1f, 2f))
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "btn",
            createdByKind[RemoteComponentKind.BUTTON]!!,
            listOf(RemotePropEntry.ofString("text", "OK"), RemotePropEntry.ofString("icon", "ok.svg")),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "dd",
            createdByKind[RemoteComponentKind.DROPDOWN]!!,
            listOf(RemotePropEntry.ofString("label", "More"), RemotePropEntry.ofStringPairs("items", listOf("k" to "V"))),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "tf",
            createdByKind[RemoteComponentKind.TEXT_INPUT]!!,
            listOf(
                RemotePropEntry.ofString("value", "abc"),
                RemotePropEntry.ofString("placeholder", "Type"),
                RemotePropEntry.ofString("label", "Name"),
                RemotePropEntry.ofBoolean("readOnly", true),
                RemotePropEntry.ofBoolean("passwordMode", false),
                RemotePropEntry.ofBoolean("multiline", false)
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "sel",
            createdByKind[RemoteComponentKind.SELECT]!!,
            listOf(
                RemotePropEntry.ofStringPairs("options", listOf("1" to "One")),
                RemotePropEntry.ofString("selectedValue", "1")
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "cb",
            createdByKind[RemoteComponentKind.CHECKBOX]!!,
            listOf(RemotePropEntry.ofString("label", "Agree"), RemotePropEntry.ofBoolean("checked", true)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "rs",
            createdByKind[RemoteComponentKind.RANGE_SLIDER]!!,
            listOf(RemotePropEntry.ofDouble("value", 42.0)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "pb",
            createdByKind[RemoteComponentKind.PROGRESS_BAR]!!,
            listOf(
                RemotePropEntry.ofFloat("progress", 0.5f),
                RemotePropEntry.ofBoolean("indeterminate", true),
                RemotePropEntry.ofBoolean("busy", true),
                RemotePropEntry.ofString("label", "50%")
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "sp",
            createdByKind[RemoteComponentKind.SPINNER]!!,
            listOf(RemotePropEntry.ofBoolean("growStyle", true), RemotePropEntry.ofString("label", "Spin")),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "m",
            createdByKind[RemoteComponentKind.MENU]!!,
            listOf(RemotePropEntry.ofString("label", "File"), RemotePropEntry.ofString("icon", "f.svg")),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "mi",
            createdByKind[RemoteComponentKind.MENU_ITEM]!!,
            listOf(
                RemotePropEntry.ofString("label", "Save"),
                RemotePropEntry.ofString("icon", "s.svg"),
                RemotePropEntry.ofString("shortcutText", "Ctrl+S"),
                RemotePropEntry.ofBoolean("checked", true)
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "nb",
            createdByKind[RemoteComponentKind.NAVBAR]!!,
            listOf(
                RemotePropEntry.ofString("brandTitle", "App"),
                RemotePropEntry.ofString("brandIcon", "b.svg"),
                RemotePropEntry.ofBoolean("showBrand", true),
                RemotePropEntry.ofNull("showBrand")
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "bnb",
            createdByKind[RemoteComponentKind.BOTTOM_NAVIGATION_BAR]!!,
            listOf(
                RemotePropEntry.ofStringTriples("items", listOf(Triple("h", "Home", "h.svg"))),
                RemotePropEntry.ofString("selectedItemId", "h")
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "tab",
            createdByKind[RemoteComponentKind.TAB]!!,
            listOf(
                RemotePropEntry.ofString("title", "Tab1"),
                RemotePropEntry.ofString("icon", "t.svg"),
                RemotePropEntry.ofString("tooltip", "Tip"),
                RemotePropEntry.ofBoolean("closable", true),
                RemotePropEntry.ofBoolean("dirty", true),
                RemotePropEntry.ofInt("iconSizePx", 20),
                RemotePropEntry.ofString("iconPlacement", TabIconPlacement.TOP.name),
                RemotePropEntry.ofBoolean("tintToTheme", false)
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "tc",
            tabContainer,
            listOf(
                RemotePropEntry.ofString("tabPosition", TabPosition.BOTTOM.name),
                RemotePropEntry.ofString("tabBarStyle", TabBarStyle.PILLS.name),
                RemotePropEntry.ofInt("selectedTabIndex", 0)
            ),
            session
        )
        val dockPanel = createdByKind[RemoteComponentKind.DOCK_PANEL] as DockPanel
        RemoteClientComponentFactory.applyProps(
            "dp",
            dockPanel,
            listOf(
                RemotePropEntry.ofString("title", "Inspector"),
                RemotePropEntry.ofString("icon", "insp.svg"),
                RemotePropEntry.ofBoolean("collapsed", true),
                RemotePropEntry.ofBoolean("floating", false),
                RemotePropEntry.ofStringTriples("headerActions", listOf(Triple("pin", "Pin", "pin.svg")))
            ),
            session
        )
        dockPanel.headerActions.firstOrNull()?.onClick?.invoke()
        RemoteClientComponentFactory.applyProps(
            "da",
            createdByKind[RemoteComponentKind.DOCK_AREA]!!,
            listOf(RemotePropEntry.ofBoolean("collapsed", true)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "dg",
            createdByKind[RemoteComponentKind.DOCK_GROUP]!!,
            listOf(RemotePropEntry.ofString("groupMode", DockGroupMode.TABS.name), RemotePropEntry.ofInt("activePanelIndex", 0)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "dws",
            createdByKind[RemoteComponentKind.DOCK_WORKSPACE]!!,
            listOf(RemotePropEntry.ofString("windowMode", StudioWindowMode.SINGLE_WINDOW_MODE.name)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "tp",
            createdByKind[RemoteComponentKind.TOOL_PALETTE]!!,
            listOf(
                RemotePropEntry.ofInt("columns", 2),
                RemotePropEntry.ofStringTriples("tools", listOf(Triple("brush", "Brush", "b.svg"))),
                RemotePropEntry.ofString("activeToolId", "brush"),
                RemotePropEntry.ofInt("foregroundColorArgb", RgbaColor.WHITE.toArgbInt()),
                RemotePropEntry.ofInt("backgroundColorArgb", RgbaColor.BLACK.toArgbInt())
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "sv",
            createdByKind[RemoteComponentKind.SCROLL_VIEW]!!,
            listOf(RemotePropEntry.ofBoolean("scrollToBottom", true)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "bc",
            createdByKind[RemoteComponentKind.BOOK_CONTAINER]!!,
            listOf(RemotePropEntry.ofString("documentTitle", "Manual")),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "pop",
            createdByKind[RemoteComponentKind.POPOVER]!!,
            listOf(
                RemotePropEntry.ofString("title", "Hint"),
                RemotePropEntry.ofString("placement", Placement.TOP.name),
                RemotePropEntry.ofBoolean("popupVisible", false)
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "dlg",
            createdByKind[RemoteComponentKind.DIALOG_WINDOW]!!,
            listOf(
                RemotePropEntry.ofString("title", "Prefs"),
                RemotePropEntry.ofBoolean("modal", true),
                RemotePropEntry.ofBoolean("fullscreen", false),
                RemotePropEntry.ofBoolean("closable", true),
                RemotePropEntry.ofBoolean("dismissOnBackdropClick", true),
                RemotePropEntry.ofString("presentationStyle", DialogPresentationStyle.WINDOW_MODAL.name),
                RemotePropEntry.ofBoolean("dialogOpen", false)
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "ll",
            createdByKind[RemoteComponentKind.LAZY_LIST]!!,
            listOf(RemotePropEntry.ofString("orientation", Orientation.VERTICAL.name)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "lg",
            createdByKind[RemoteComponentKind.LAZY_GRID]!!,
            listOf(RemotePropEntry.ofInt("columns", 3), RemotePropEntry.ofInt("minColumnWidthPx", 80)),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "tv",
            treeView,
            listOf(
                RemotePropEntry.ofString("selectedNodeId", "child"),
                RemotePropEntry.ofStringTriples(
                    "treeNodes",
                    listOf(
                        Triple("root", "Root", "|1|folder.svg"),
                        Triple("child", "Child", "root|0|")
                    )
                )
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "cnt",
            createdByKind[RemoteComponentKind.CONTAINER]!!,
            listOf(
                RemotePropEntry.ofString("ownerWindowId", "w_1"),
                RemotePropEntry.ofNull("ownerWindowId")
            ),
            session
        )
        RemoteClientComponentFactory.applyProps(
            "ext",
            createdByKind[RemoteComponentKind.EXTENSION]!!,
            listOf(RemotePropEntry.ofBoolean("rdcHandled", true)),
            session
        )

        // Tree mutations
        val containerId = session.components.entries.first { it.value === createdByKind[RemoteComponentKind.CONTAINER] }.key
        val buttonId = session.components.entries.first { it.value === createdByKind[RemoteComponentKind.BUTTON] }.key
        val tcId = session.components.entries.first { it.value === tabContainer }.key
        val tabId = session.components.entries.first { it.value === createdByKind[RemoteComponentKind.TAB] }.key
        val mdId = session.components.entries.first { it.value === createdByKind[RemoteComponentKind.MARKDOWN_VIEW] }.key
        val dwsId = session.components.entries.first { it.value === createdByKind[RemoteComponentKind.DOCK_WORKSPACE] }.key
        val daId = session.components.entries.first { it.value === createdByKind[RemoteComponentKind.DOCK_AREA] }.key
        val lblId = session.components.entries.first { it.value === createdByKind[RemoteComponentKind.TEXT] }.key

        var attachedRoot: AbstractComponent? = null
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ATTACH_ROOT, "w", containerId),
            session.components
        ) { attachedRoot = it }
        expect(attachedRoot === createdByKind[RemoteComponentKind.CONTAINER]).toBe(true)

        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_CHILD, containerId, buttonId, index = 0),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.REMOVE_CHILD, containerId, buttonId),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_CHILD, containerId, buttonId, index = 99),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.CLEAR_CHILDREN, containerId),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_TAB, tcId, mdId, extraId = tabId),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_TAB, tcId, lblId, extraId = "FallbackTab"),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.SET_CUSTOM_TAB_HEADER, tabId, buttonId),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.REMOVE_TAB, tcId, index = 0),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.SET_CENTRAL_DOCUMENT, dwsId, containerId),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.ATTACH_DOCK_AREA, dwsId, daId, extraId = DockPosition.LEFT.name),
            session.components
        ) {}
        RemoteClientComponentFactory.applyTreeMutation(
            RemoteTreeMutationMessage(RemoteTreeMutationKind.DISPOSE, containerId),
            session.components
        ) {}
    }

    it("covers RemoteStyledVisualsSnapshot, RemoteStyleMapper, and protocol edge cases") {
        val fullSpec = StyledVisualSpec(
            backgroundColor = RgbaColor(10, 20, 30, 255),
            textColor = RgbaColor(240, 240, 245, 255),
            borderColor = RgbaColor(80, 90, 100, 255),
            borderWidthPx = 2f,
            borderStyle = CssBorderStyle.SOLID,
            borderRadiusPx = 8f,
            opacity = 0.9f,
            padding = EdgeInsets(4, 6, 8, 10),
            widthPx = 200,
            heightPx = 100,
            minWidthPx = 50,
            minHeightPx = 30,
            gapPx = 6,
            boxShadowColor = RgbaColor(0, 0, 0, 128),
            boxShadowBlurPx = 12f,
            focusRingColor = RgbaColor(50, 150, 255, 255),
            focusRingWidthPx = 3f,
            backdropBlurPx = 14f,
            placeholderColor = RgbaColor(140, 140, 140, 255),
            fontSizePx = 15f,
            fontFamily = "Inter",
            fontWeightNumeric = 600
        )
        val snap = RemoteStyledVisualsSnapshot.fromStyledVisualSpec(fullSpec)
        val writer = WritableByteBuffer(256, ByteOrder.BIG_ENDIAN)
        snap.writeTo(writer)
        val decodedSnap = RemoteStyledVisualsSnapshot.readFrom(ReadableByteBuffer(writer.toByteArray(), ByteOrder.BIG_ENDIAN))
        val roundTripped = decodedSnap.toStyledVisualSpec()
        expect(roundTripped.borderStyle).toBe(CssBorderStyle.SOLID)
        expect(roundTripped.padding).toEqual(EdgeInsets(4, 6, 8, 10))
        expect(roundTripped.fontFamily).toBe("Inter")
        expect(RemoteStyleMapper.toVisualSnapshot(null)).toBeNull()
        expect(RemoteStyleMapper.toVisualSnapshot(fullSpec)).toEqual(snap)

        val computed = ComputedStyle(
            width = CssLength(50f, CssUnit.PERCENT),
            height = CssLength(100f, CssUnit.PX),
            minWidth = CssLength(10f, CssUnit.PX),
            minHeight = CssLength(10f, CssUnit.PX),
            maxWidth = CssLength(500f, CssUnit.PX),
            maxHeight = CssLength(400f, CssUnit.PX),
            padding = CssEdgeLengths(CssLength(8f, CssUnit.PX)),
            margin = CssEdgeLengths(CssLength(4f, CssUnit.PX)),
            gap = CssLength(6f, CssUnit.PX),
            flexGrow = 1f,
            flexShrink = 0f,
            flexDirection = FlexDirection.ROW,
            flexWrap = FlexWrap.WRAP,
            justifyContent = JustifyContent.CENTER,
            alignItems = AlignItems.CENTER,
            alignSelf = AlignSelf.STRETCH,
            display = CssDisplay.FLEX,
            position = CssPosition.RELATIVE,
            overflow = OverflowBehavior.AUTO,
            opacity = 0.95f,
            zIndex = 3,
            backgroundColor = RgbaColor.BLACK,
            textColor = RgbaColor.WHITE,
            borderColor = RgbaColor.BLUE,
            borderWidth = CssEdgeLengths(CssLength(1f, CssUnit.PX)),
            borderRadius = CssCornerRadii(CssLength(6f, CssUnit.PX)),
            fontSize = CssLength(14f, CssUnit.PX),
            fontWeightNumeric = 700,
            textAlign = TextAlignment.CENTER
        )
        val compStyle = ComponentStyle().apply {
            width = CssLength(220f, CssUnit.PX)
            height = CssLength(80f, CssUnit.PERCENT)
            padding = CssEdgeLengths(CssLength(5f, CssUnit.PX))
            margin = CssEdgeLengths(CssLength(3f, CssUnit.PX))
            gap = CssLength(4f, CssUnit.PX)
            flexGrow = 2f
            flexShrink = 1f
            flexDirection = FlexDirection.COLUMN
            flexWrap = FlexWrap.NOWRAP
            justifyContent = JustifyContent.BETWEEN
            alignItems = AlignItems.START
            alignSelf = AlignSelf.END
            display = CssDisplay.BLOCK
            position = CssPosition.ABSOLUTE
            overflow = OverflowBehavior.HIDDEN
            opacity = 0.8f
            zIndex = 9
            backgroundColor = RgbaColor.RED
            color = RgbaColor.GREEN
            borderColor = RgbaColor.GOLD
            borderWidth = CssEdgeLengths(CssLength(2f, CssUnit.PX))
            borderRadius = CssCornerRadii(CssLength(10f, CssUnit.PX))
            fontSize = CssLength(16f, CssUnit.PX)
            fontWeightNumeric = 500
            textAlign = TextAlignment.END
        }
        val bs = ComponentBootstrap().apply {
            setType(BootstrapType.PRIMARY)
            setSize(BootstrapSize.LG)
            setOutline(true)
            setDisplay(DisplayMode.FLEX)
            setGap(SpacingScale.S2)
            setPadding(SpacingScale.S3)
            setMargin(SpacingScale.S1)
            setTextAlignment(TextAlignment.CENTER)
        }
        var payload = RemoteStyleMapper.mergeComputed(null, computed)
        payload = RemoteStyleMapper.mergeComponentStyle(payload, compStyle)
        payload = RemoteStyleMapper.mergeBootstrap(payload, bs).copy(
            styledBaseVisuals = snap,
            styledHoverVisuals = snap,
            styledFocusVisuals = snap,
            styledActiveVisuals = snap,
            styledDisabledVisuals = snap
        )

        val caps = RemoteClientCapabilitiesSnapshot()
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        val styleMsg = RemoteUpdateStyleMessage(
            componentId = "s",
            customClasses = "cls-a cls-b",
            visible = false,
            enabled = false,
            tooltipText = "Styled tip",
            attributes = mapOf("data-k" to "v"),
            stylePayload = payload
        )
        listOf(
            StyledContainer("sc"),
            StyledComponent("scomp"),
            StyledButton("sb"),
            StyledTextField(styledClassPrefix = "stf")
        ).forEach { target ->
            RemoteClientComponentFactory.applyStyle(target, styleMsg)
            expect(target.hasClass("cls-a")).toBe(true)
            expect(target.isVisible).toBe(false)
            expect(target.isEnabled).toBe(false)
            expect(target.tooltipText).toBe("Styled tip")
        }

        // RemoteProtocolFrame equals/hashCode & RemoteFrameCodec errors
        val frameA = RemoteProtocolFrame(RemoteMessageType.HELLO, 1L, byteArrayOf(1, 2, 3))
        val frameB = RemoteProtocolFrame(RemoteMessageType.HELLO, 1L, byteArrayOf(1, 2, 3))
        expect(frameA == frameB).toBe(true)
        expect(frameA.hashCode()).toBe(frameB.hashCode())
        expect(frameA == RemoteProtocolFrame(RemoteMessageType.GOODBYE, 1L, byteArrayOf(1, 2, 3))).toBe(false)
        listOf<() -> Unit>(
            { RemoteFrameCodec.encodeFrameBody(RemoteProtocolFrame(RemoteMessageType.HELLO, 1L, ByteArray(RemoteProtocolFrame.MAX_PAYLOAD_BYTES + 1))) },
            { RemoteFrameCodec.decodeFrameBody(ByteArray(4)) },
            { RemoteFrameCodec.decodeFrameBody(ByteArray(RemoteProtocolFrame.HEADER_SIZE_BYTES)) },
            { RemoteFrameCodec.decodeLengthPrefixedSingle(ByteArray(4)) },
            {
                val badLen = WritableByteBuffer(24, ByteOrder.BIG_ENDIAN).apply {
                    writeInt(1)
                    writeBytes(ByteArray(20))
                }.toByteArray()
                RemoteFrameCodec.decodeLengthPrefixedSingle(badLen)
            }
        ).forEach { fn ->
            var failed = false
            try { fn() } catch (_: IllegalArgumentException) { failed = true }
            expect(failed).toBe(true)
        }
        val chrome = RemoteWindowChromeMessage(windowId = "w1", title = "T")
        expect(chrome.messageType).toBe(RemoteMessageType.WINDOW_CHROME)
    }

    it("covers Remote server peers, RemoteComponentRegistry, InMemory transport edge cases, and RemoteFragments") {
        val srvSession = RdcServerSessionBridge()
        val factory = RemoteNativeFactory(srvSession)
        val extHandler = RdcTestExtensionHandler()
        RemoteComponentRegistry.registerHandler(extHandler)
        expect(RemoteComponentRegistry.registeredExtensionKeys().contains("rdc-ext")).toBe(true)

        val extComp = Container("ext-host").apply { setAttribute("data-rdc-ext", "true") }
        expect(RemoteComponentRegistry.createServerNativeImpl(extComp, srvSession)).toBeNotNull()
        RemoteComponentRegistry.dispatchServerCommand("rdc-ext", "cid", byteArrayOf(9), srvSession)
        expect(extHandler.serverCommandPayload?.contentEquals(byteArrayOf(9))).toBe(true)
        val cliBridge = RdcClientSessionBridge()
        RemoteComponentRegistry.dispatchClientCommand("rdc-ext", "cid", extComp, byteArrayOf(7), cliBridge)
        expect(extHandler.clientCommandPayload?.contentEquals(byteArrayOf(7))).toBe(true)
        RemoteComponentRegistry.dispatchClientServiceCommand("rdc-ext", "svc", byteArrayOf(5), cliBridge)
        expect(extHandler.serviceCommandPayload?.contentEquals(byteArrayOf(5))).toBe(true)
        RemoteComponentRegistry.notifyClientConnected(cliBridge)
        RemoteComponentRegistry.notifyClientDisconnected(cliBridge)
        RemoteComponentRegistry.notifyServerSessionStarted(srvSession)
        RemoteComponentRegistry.notifyServerSessionClosed(srvSession)
        expect(extHandler.connectedCount).toBe(1)
        expect(extHandler.disconnectedCount).toBe(1)
        expect(extHandler.serverStartedCount).toBe(1)
        expect(extHandler.serverClosedCount).toBe(1)
        RemoteComponentRegistry.unregisterHandler(extHandler)

        // RemoteTabContainerNativeImpl
        val tabs = factory.createTabContainer() as RemoteTabContainerNativeImpl
        val tab = factory.createTab(true) as RemoteTabNativeImpl
        val content = factory.createContainer() as RemoteContainerNativeImpl
        var selIdx = -1
        var closeReqIdx = -1
        tabs.setOnTabSelected { selIdx = it }
        tabs.setOnTabCloseRequested { closeReqIdx = it; true }
        tabs.addTabNative(tab, content, 0)
        tabs.addTabNative("Title2", content, 1)
        tabs.setTabTitleNative(1, "Renamed2")
        tabs.setTabPositionNative(TabPosition.BOTTOM)
        tabs.setTabBarStyleNative(TabBarStyle.PILLS)
        tabs.setFullWidthTabsNative(true)
        tabs.setSelectedTabIndex(1, true)
        expect(tabs.getSelectedTabIndex()).toBe(1)
        tabs.dispatchRemoteEvent(RemoteEventMessage(tabs.componentId, RemoteEventKind.TAB_SELECTED, intValue = 0))
        tabs.dispatchRemoteEvent(RemoteEventMessage(tabs.componentId, RemoteEventKind.TAB_CLOSE_REQUESTED, intValue = 1))
        expect(selIdx).toBe(0)
        expect(closeReqIdx).toBe(1)
        tabs.removeTabNative(1)

        // RemoteImageNativeImpl
        val rImg = factory.createImage() as RemoteImageNativeImpl
        rImg.setSourceUrl("http://x/1.png")
        expect(rImg.getSourceUrl()).toBe("http://x/1.png")
        rImg.setPlaceholderUrl("p.png")
        expect(rImg.getPlaceholderUrl()).toBe("p.png")
        rImg.setFallbackText("Alt")
        rImg.setObjectFit(ObjectFit.FILL)
        expect(rImg.getObjectFit()).toBe(ObjectFit.FILL)
        rImg.setAntialiasing(false)
        expect(rImg.isAntialiasing()).toBe(false)
        rImg.setTintColor(RgbaColor.GREEN)
        expect(rImg.getTintColor()).toBe(RgbaColor.GREEN)
        rImg.setTintColor(null)
        rImg.setTintMode(ImageTintMode.MULTIPLY)
        expect(rImg.getTintMode()).toBe(ImageTintMode.MULTIPLY)
        var badImg = false
        try {
            rImg.setImageBuffer(ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(1)))
        } catch (_: UnsupportedBackendCapabilityException) {
            badImg = true
        }
        expect(badImg).toBe(true)

        // RemoteDockWorkspaceNativeImpl & RemotePopoverNativeImpl
        val dws = factory.createDockWorkspace() as RemoteDockWorkspaceNativeImpl
        dws.setCentralDocumentNative(content)
        dws.attachDockAreaNative(DockPosition.LEFT, factory.createDockArea() as RemoteDockAreaNativeImpl)
        dws.setWindowModeNative("FLOATING")

        val pop = factory.createPopover() as RemotePopoverNativeImpl
        pop.setTitle("Menu")
        pop.setPlacement(Placement.BOTTOM)
        pop.showAnchored(content, 4, 8)
        pop.hide()

        // RemoteApplicationNativeImpl & RemoteWindowNativeImpl
        val rApp = RemoteApplicationNativeImpl(srvSession)
        expect(rApp.nativeApplication).toBe(srvSession.sessionId)
        rApp.setThemeConfig(ThemeConfig.DEFAULT)
        expect(rApp.getThemeConfig()).toBe(ThemeConfig.DEFAULT)
        val sheet = object : PrecompiledStyleSheet {
            override val name: String = "remote-theme"
            override val styleSheet: CssStyleSheet = CssStyleSheet()
            override val rawCss: String = ".x{}"
            override val sourcePath: String = "remote-theme.css"
        }
        rApp.addStyleSheet(sheet)
        expect(rApp.activeStyleSheets().size).toBe(1)
        rApp.removeStyleSheet(sheet)
        rApp.setSystemApplicationMenu(factory.createMenu() as RemoteMenuNativeImpl, "MyApp")
        var loopStarted = false
        rApp.runEventLoop { loopStarted = true }
        expect(loopStarted).toBe(true)
        var offlineFlag: Boolean? = null
        rApp.setOnOfflineChanged { offlineFlag = it }
        srvSession.listeners[RemoteApplicationNativeImpl.APP_COMPONENT_ID]?.invoke(
            RemoteEventMessage(RemoteApplicationNativeImpl.APP_COMPONENT_ID, RemoteEventKind.EXTENSION_EVENT, stringValue = "connectivity", boolValue = true)
        )
        expect(offlineFlag).toBe(true)
        srvSession.listeners[RemoteApplicationNativeImpl.APP_COMPONENT_ID]?.invoke(
            RemoteEventMessage(RemoteApplicationNativeImpl.APP_COMPONENT_ID, RemoteEventKind.VALUE_CHANGED, stringValue = "online", boolValue = true)
        )
        expect(offlineFlag).toBe(false)
        rApp.exitApplication(0)

        val rWin = factory.createWindow() as RemoteWindowNativeImpl
        expect(rWin.supportsMultiWindow).toBe(true)
        expect(rWin.supportsEmbeddedMenuBarInTitleBar).toBe(srvSession.clientCapabilities.titleCapabilities.supportsEmbeddedMenuBar)
        expect(rWin.supportsNavbarMenuBar).toBe(false)
        expect(rWin.supportsMobileNavbarMenuBar).toBe(false)
        rWin.setWindowIcon("app.svg")
        rWin.setWindowPosition(10, 15)
        expect(rWin.getWindowPosition()).toEqual(Point(10f, 15f))
        rWin.setFullscreen(true, DisplayCutoutMode.ALWAYS)
        rWin.setBottomNavigationBarNative(factory.createBottomNavigationBar())
        rWin.configureAsToolModalWindow(null, showInTaskbar = false, minimizable = false, alwaysOnTopOfOwner = true)
        var resizedTo: Size? = null
        var winState: WindowState? = null
        var focusedFlag: Boolean? = null
        var closeReqCount = 0
        rWin.setOnWindowResize { resizedTo = Size(it.widthPx, it.heightPx) }
        rWin.setOnWindowStateChanged { winState = it }
        rWin.setOnWindowFocusChanged { focusedFlag = it }
        rWin.setOnWindowCloseRequested { closeReqCount++; true }
        rWin.dispatchRemoteEvent(RemoteEventMessage(rWin.componentId, RemoteEventKind.WINDOW_RESIZE, width = 1024, height = 768))
        rWin.dispatchRemoteEvent(RemoteEventMessage(rWin.componentId, RemoteEventKind.WINDOW_STATE_CHANGED, stringValue = WindowState.MAXIMIZED.name))
        rWin.dispatchRemoteEvent(RemoteEventMessage(rWin.componentId, RemoteEventKind.WINDOW_FOCUS_CHANGED, boolValue = true))
        rWin.dispatchRemoteEvent(RemoteEventMessage(rWin.componentId, RemoteEventKind.WINDOW_CLOSE_REQUESTED))
        expect(resizedTo).toEqual(Size(1024, 768))
        expect(winState).toBe(WindowState.MAXIMIZED)
        expect(focusedFlag).toBe(true)
        expect(closeReqCount).toBe(1)

        // RemoteBaseNativeImpl WHEEL / KEY / CONTEXT / POINTER events
        var wheelEvents = 0
        var keyDowns = 0
        var keyUps = 0
        var ctxMenus = 0
        content.setOnWheel { wheelEvents++ }
        content.setOnKeyDown { keyDowns++ }
        content.setOnKeyUp { keyUps++ }
        content.setOnContextMenu { ctxMenus++ }
        content.dispatchRemoteEvent(RemoteEventMessage(content.componentId, RemoteEventKind.WHEEL, deltaY = 1f))
        content.dispatchRemoteEvent(RemoteEventMessage(content.componentId, RemoteEventKind.KEY_DOWN, key = "A"))
        content.dispatchRemoteEvent(RemoteEventMessage(content.componentId, RemoteEventKind.KEY_UP, key = "A"))
        content.dispatchRemoteEvent(RemoteEventMessage(content.componentId, RemoteEventKind.CONTEXT_MENU, x = 5f, y = 5f))
        expect(wheelEvents).toBe(1)
        expect(keyDowns).toBe(1)
        expect(keyUps).toBe(1)
        expect(ctxMenus).toBe(1)
        content.dispose()

        // InMemoryRemoteTransportPair buffered frame before listener + disposables + RemoteUiServer/Client lifecycle
        val pair = InMemoryRemoteTransportPair("buf-test")
        pair.client.sendFrame(RemoteProtocolFrame(RemoteMessageType.HELLO, 1L, byteArrayOf()))
        var receivedPreBuffered = 0
        val fSub = pair.server.onFrame { receivedPreBuffered++ }
        val cSub = pair.server.onClose {}
        val eSub = pair.server.onError {}
        expect(receivedPreBuffered).toBe(1)
        fSub.dispose(); cSub.dispose(); eSub.dispose()
        pair.client.close()
        pair.client.onClose {}.dispose()

        // Live InMemory RemoteConnectFragment.connectAndPush & RemoteFragment lifecycle
        val caps = RemoteClientCapabilitiesSnapshot()
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        val server = RemoteUiServer(
            RemoteServerConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "rdc-live-ep")
        ) {
            object : Fragment() {
                init {
                    pageTitle = "RDC Live"
                    addChild(Text("Live Body"))
                }
            }
        }.start()
        try {
            val win = Window("Host", Size(800, 600))
            val host = FragmentHostFragment()
            val connectFrag = RemoteConnectFragment(
                initialConfig = RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "rdc-live-ep"),
                onQuickLoopbackRequested = { RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = "rdc-live-ep") }
            )
            win.setFragment(host)
            host.setRootFragment(connectFrag)
            win.show(GenericUI.activeFactory!!)
            expect(connectFrag.buildConnectConfig().transport).toBe(RemoteTransportKind.IN_MEMORY)
            val client = connectFrag.connectAndPush(connectFrag.buildConnectConfig())
            var waited = 0
            while (waited < 50 && client.activeRootComponent == null) {
                delay(10)
                waited++
            }
            client.reportConnectivity(true)
            client.sendExtensionCommand("rdc-ext", "svc", byteArrayOf(1, 2))
            client.flushPendingUiUpdates()
            expect(client.componentCount() > 0).toBe(true)
            client.close()
            win.close()
        } finally {
            server.close()
        }
    }
}
