package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.media.Image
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
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.lazy.LazyGrid
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.navigation.BottomNavigationBar
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.shell.Menu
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
import com.nexustools.genericui.core.GenericUI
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
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.dock.StudioWindowMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.ext.remote.client.RemoteClientComponentFactory
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.peer.RemoteBaseNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteStyledVisualsSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTitleBarSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdatePropsMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteWindowChromeMessage
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.InMemoryRemoteTransportRegistry
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class W11ClientBridge : RemoteClientSessionBridge {
    val events = mutableListOf<RemoteEventMessage>()
    val commands = mutableListOf<Triple<String, String, String>>()
    val byId = linkedMapOf<String, AbstractComponent>()
    override fun findComponent(componentId: String): AbstractComponent? = byId[componentId]
    override fun sendEvent(event: RemoteEventMessage) { events.add(event) }
    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        commands.add(Triple(extensionKey, componentId, payload.decodeToString()))
    }
}

private class W11ServerBridge(
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot
) : RemoteServerSessionBridge {
    override val sessionId: String = "w11-srv"
    val sent = mutableListOf<RemoteMessage>()
    var unregisteredId: String? = null
    override fun allocateComponentId(prefix: String): String = "$prefix-1"
    override fun send(message: RemoteMessage) { sent.add(message) }
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}
    override fun unregisterEventListener(componentId: String) { unregisteredId = componentId }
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

private class W11RecordingNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.CONTAINER,
    componentClassPrefix = "div",
    htmlTag = "div",
    session = session
) {
    val specificEvents = mutableListOf<RemoteEventMessage>()
    override fun handleSpecificEvent(event: RemoteEventMessage) {
        specificEvents.add(event)
    }
}

@JestSuite
val wave11RemoteCommonCoverageSuite: JestSuiteNode = jestSuite("Wave11RemoteCommonCoverageTest") {

    afterEach {
        InMemoryRemoteTransportRegistry.clearForTests()
    }

    it("covers RemoteClientComponentFactory applyProps, applyTreeMutation, and TreeView/Dialog callbacks across all widget types") {
        val prevFactory = GenericUI.activeFactory
        val caps = RemoteClientCapabilitiesSnapshot(backendTarget = BackendTarget.Swing, viewportWidth = 800, viewportHeight = 600)
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        try {
            val bridge = W11ClientBridge()
            val pngBytes = LibPngCodec.encode(ImageBuffer(2, 2, PixelFormat.RGBA_8888).apply {
                setPixel(0, 0, RgbaColor.RED)
            })

            val txt = Text("old").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps(
                "txt", txt,
                listOf(RemotePropEntry.ofString("text", "new"), RemotePropEntry.ofNull("maxLines"), RemotePropEntry.ofInt("maxLines", 2)),
                bridge
            )
            expect(txt.text).toEqual("new")
            expect(txt.maxLines).toBe(2)

            val md = MarkdownView().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("md", md, listOf(RemotePropEntry.ofString("markdown", "# H1")), bridge)
            expect(md.markdown).toEqual("# H1")

            val img = Image().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps(
                "img", img,
                listOf(
                    RemotePropEntry.ofString("sourceUrl", "https://a.test/x.png"),
                    RemotePropEntry.ofNull("imageBufferPng"),
                    RemotePropEntry.ofBytes("imageBufferPng", pngBytes),
                    RemotePropEntry.ofString("placeholderUrl", "p.png"),
                    RemotePropEntry.ofString("fallbackText", "alt"),
                    RemotePropEntry.ofString("objectFit", ObjectFit.CONTAIN.name),
                    RemotePropEntry.ofBoolean("antialiasing", false),
                    RemotePropEntry.ofNull("tintColorArgb"),
                    RemotePropEntry.ofInt("tintColorArgb", 0xFF112233.toInt()),
                    RemotePropEntry.ofString("tintMode", ImageTintMode.SRC_IN.name)
                ),
                bridge
            )
            expect(img.fallbackText).toEqual("alt")
            expect(img.objectFit).toEqual(ObjectFit.CONTAIN)

            val tbl = Table().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps(
                "tbl", tbl,
                listOf(
                    RemotePropEntry.ofStringList("headers", listOf("A", "B")),
                    RemotePropEntry.ofStringMatrix("rows", listOf(listOf("1", "2"))),
                    RemotePropEntry.ofBoolean("striped", true),
                    RemotePropEntry.ofBoolean("hoverable", true),
                    RemotePropEntry.ofFloatArray("columnWeights", floatArrayOf(1f, 2f))
                ),
                bridge
            )
            expect(tbl.isStriped).toBe(true)

            val btn = Button("B").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("btn", btn, listOf(RemotePropEntry.ofString("text", "Go"), RemotePropEntry.ofString("icon", "ic")), bridge)
            expect(btn.text).toEqual("Go")
            expect(btn.icon).toEqual("ic")

            val dd = DropdownButton("D").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("dd", dd, listOf(RemotePropEntry.ofString("label", "Pick"), RemotePropEntry.ofStringPairs("items", listOf("k" to "V"))), bridge)
            expect(dd.label).toEqual("Pick")

            val tf = TextField().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps(
                "tf", tf,
                listOf(
                    RemotePropEntry.ofString("value", "v1"),
                    RemotePropEntry.ofString("placeholder", "ph"),
                    RemotePropEntry.ofString("label", "lbl"),
                    RemotePropEntry.ofBoolean("readOnly", true),
                    RemotePropEntry.ofBoolean("passwordMode", true),
                    RemotePropEntry.ofBoolean("multiline", true)
                ),
                bridge
            )
            expect(tf.value).toEqual("v1")
            expect(tf.isReadOnly).toBe(true)

            val sel = Select().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("sel", sel, listOf(RemotePropEntry.ofStringPairs("options", listOf("a" to "Alpha")), RemotePropEntry.ofString("selectedValue", "a")), bridge)
            expect(sel.selectedValue).toEqual("a")

            val cb = CheckBox("C").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("cb", cb, listOf(RemotePropEntry.ofString("label", "Chk"), RemotePropEntry.ofBoolean("checked", true)), bridge)
            expect(cb.isChecked).toBe(true)

            val rs = RangeSlider().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("rs", rs, listOf(RemotePropEntry.ofDouble("value", 42.0)), bridge)
            expect(rs.value).toBe(42.0)

            val pb = ProgressBar().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("pb", pb, listOf(RemotePropEntry.ofFloat("progress", 0.5f), RemotePropEntry.ofBoolean("indeterminate", true), RemotePropEntry.ofBoolean("busy", true), RemotePropEntry.ofString("label", "50%")), bridge)
            expect(pb.isIndeterminate).toBe(true)

            val sp = Spinner().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("sp", sp, listOf(RemotePropEntry.ofBoolean("growStyle", true), RemotePropEntry.ofString("label", "Load")), bridge)
            expect(sp.growStyle).toBe(true)

            val menu = Menu("M").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("menu", menu, listOf(RemotePropEntry.ofString("label", "File"), RemotePropEntry.ofString("icon", "f.png")), bridge)
            expect(menu.getLabel()).toEqual("File")

            val mi = MenuItem("Open").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("mi", mi, listOf(RemotePropEntry.ofString("label", "Save"), RemotePropEntry.ofString("icon", "s.png"), RemotePropEntry.ofString("shortcutText", "Ctrl+S"), RemotePropEntry.ofBoolean("checked", true)), bridge)
            expect(mi.getLabel()).toEqual("Save")

            val nav = Navbar().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("nav", nav, listOf(RemotePropEntry.ofString("brandTitle", "App"), RemotePropEntry.ofString("brandIcon", "b.png"), RemotePropEntry.ofNull("showBrand"), RemotePropEntry.ofBoolean("showBrand", true)), bridge)
            expect(nav.brandTitle).toEqual("App")

            val bnb = BottomNavigationBar().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("bnb", bnb, listOf(RemotePropEntry.ofStringTriples("items", listOf(Triple("home", "Home", "h.png"))), RemotePropEntry.ofString("selectedItemId", "home")), bridge)
            expect(bnb.selectedItemId).toEqual("home")

            val tab = Tab("T").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("tab", tab, listOf(RemotePropEntry.ofString("title", "T2"), RemotePropEntry.ofString("icon", "t.png"), RemotePropEntry.ofString("tooltip", "tt"), RemotePropEntry.ofBoolean("closable", false), RemotePropEntry.ofBoolean("dirty", true), RemotePropEntry.ofInt("iconSizePx", 14), RemotePropEntry.ofString("iconPlacement", TabIconPlacement.TOP.name), RemotePropEntry.ofBoolean("tintToTheme", false)), bridge)
            expect(tab.isDirty).toBe(true)

            val tc = TabContainer().apply { ensureNativeImpl(); addTab(tab, Text("B")) }
            RemoteClientComponentFactory.applyProps("tc", tc, listOf(RemotePropEntry.ofString("tabPosition", TabPosition.BOTTOM.name), RemotePropEntry.ofString("tabBarStyle", TabBarStyle.PILLS.name), RemotePropEntry.ofInt("selectedTabIndex", 0)), bridge)
            expect(tc.tabPosition).toEqual(TabPosition.BOTTOM)

            val dp = DockPanel("dp1", "Panel").apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("dp", dp, listOf(RemotePropEntry.ofString("title", "DP2"), RemotePropEntry.ofString("icon", "i.svg"), RemotePropEntry.ofBoolean("collapsed", true), RemotePropEntry.ofBoolean("floating", false), RemotePropEntry.ofStringTriples("headerActions", listOf(Triple("act1", "Refresh", "r.svg"))), RemotePropEntry.ofStringTriples("headerActions", listOf(Triple("act1", "Refresh", "r.svg")))), bridge)
            dp.headerActions.first().onClick()
            expect(bridge.events.any { it.stringValue == "act1" }).toBe(true)

            val da = DockArea(DockPosition.LEFT).apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("da", da, listOf(RemotePropEntry.ofBoolean("collapsed", true)), bridge)
            val dg = DockGroup().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("dg", dg, listOf(RemotePropEntry.ofString("groupMode", DockGroupMode.VERTICAL_SPLIT.name), RemotePropEntry.ofInt("activePanelIndex", 0)), bridge)
            val dws = DockWorkspace().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("dws", dws, listOf(RemotePropEntry.ofString("windowMode", StudioWindowMode.MULTI_WINDOW_MODE.name)), bridge)
            val tp = ToolPalette().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("tp", tp, listOf(RemotePropEntry.ofInt("columns", 3), RemotePropEntry.ofStringTriples("tools", listOf(Triple("pen", "Pen", null))), RemotePropEntry.ofString("activeToolId", "pen"), RemotePropEntry.ofInt("foregroundColorArgb", 0xFFFFFFFF.toInt()), RemotePropEntry.ofInt("backgroundColorArgb", 0xFF000000.toInt())), bridge)
            val sv = ScrollView().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("sv", sv, listOf(RemotePropEntry.ofBoolean("scrollToBottom", true)), bridge)
            val bk = BookContainer().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("bk", bk, listOf(RemotePropEntry.ofString("documentTitle", "Manual")), bridge)
            val pop = Popover().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("pop", pop, listOf(RemotePropEntry.ofString("title", "Pop"), RemotePropEntry.ofString("placement", Placement.BOTTOM.name), RemotePropEntry.ofBoolean("popupVisible", false)), bridge)
            val dlg = RemoteClientComponentFactory.createComponent(RemoteCreateComponentMessage("dlg", RemoteComponentKind.DIALOG_WINDOW), bridge) as DialogWindow
            RemoteClientComponentFactory.applyProps("dlg", dlg, listOf(RemotePropEntry.ofString("title", "Confirm"), RemotePropEntry.ofBoolean("modal", true), RemotePropEntry.ofBoolean("fullscreen", false), RemotePropEntry.ofBoolean("closable", true), RemotePropEntry.ofBoolean("dismissOnBackdropClick", true), RemotePropEntry.ofString("presentationStyle", DialogPresentationStyle.MODAL_WINDOW.name), RemotePropEntry.ofBoolean("dialogOpen", false)), bridge)

            val ll = LazyList().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("ll", ll, listOf(RemotePropEntry.ofString("orientation", Orientation.HORIZONTAL.name)), bridge)
            val lg = LazyGrid().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("lg", lg, listOf(RemotePropEntry.ofInt("columns", 4), RemotePropEntry.ofInt("minColumnWidthPx", 80)), bridge)

            val tv = RemoteClientComponentFactory.createComponent(RemoteCreateComponentMessage("tv", RemoteComponentKind.TREE_VIEW), bridge) as TreeView<*>
            RemoteClientComponentFactory.applyProps("tv", tv, listOf(RemotePropEntry.ofString("selectedNodeId", "c1"), RemotePropEntry.ofStringTriples("treeNodes", listOf(Triple("r1", "Root", "|1|folder"), Triple("c1", "Leaf", "r1|0|file")))), bridge)

            val cont = Container().apply { ensureNativeImpl() }
            RemoteClientComponentFactory.applyProps("cont", cont, listOf(RemotePropEntry.ofString("ownerWindowId", "win-1"), RemotePropEntry.ofNull("ownerWindowId")), bridge)
            val extFallback = RemoteClientComponentFactory.createComponent(RemoteCreateComponentMessage("ext", RemoteComponentKind.EXTENSION), bridge)
            expect(extFallback).toBeNotNull()

            // Tree mutations
            val compMap = mapOf(
                "cont" to cont,
                "btn" to btn,
                "txt" to txt,
                "tc" to tc,
                "tab" to tab,
                "dws" to dws,
                "da" to da
            )
            var attachedRoot: AbstractComponent? = null
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.ATTACH_ROOT, "root", "cont"), compMap) { attachedRoot = it }
            expect(attachedRoot).toBe(cont)
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_CHILD, "cont", "btn", index = 0), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_CHILD, "cont", "txt", index = 99), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.REMOVE_CHILD, "cont", "btn"), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.CLEAR_CHILDREN, "cont"), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_TAB, "tc", "txt", extraId = "tab"), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.ADD_TAB, "tc", "btn", extraId = "T3"), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.REMOVE_TAB, "tc", index = 0), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.SET_CENTRAL_DOCUMENT, "dws", "cont"), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.ATTACH_DOCK_AREA, "dws", "da", extraId = DockPosition.LEFT.name), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.SET_CUSTOM_TAB_HEADER, "tab", "btn"), compMap) {}
            RemoteClientComponentFactory.applyTreeMutation(RemoteTreeMutationMessage(RemoteTreeMutationKind.DISPOSE, "cont"), compMap) {}
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("covers RemoteStyleMapper full payload, RemoteBaseNativeImpl event dispatch, RemoteMessageCodec all prop kinds, and RemoteUiClient titlebar") {
        val prevFactory = GenericUI.activeFactory
        val caps = RemoteClientCapabilitiesSnapshot(backendTarget = BackendTarget.Swing, viewportWidth = 800, viewportHeight = 600)
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        try {
            val fullSnap = RemoteStyledVisualsSnapshot(
                backgroundColorArgb = 0xFF102030.toInt(),
                textColorArgb = 0xFFFFFFFF.toInt(),
                borderColorArgb = 0xFF405060.toInt(),
                borderWidthPx = 2f,
                borderStyleName = CssBorderStyle.DASHED.name,
                borderRadiusPx = 6f,
                opacity = 0.85f,
                paddingTop = 4, paddingRight = 6, paddingBottom = 4, paddingLeft = 6,
                widthPx = 120, heightPx = 40, minWidthPx = 60, minHeightPx = 20, gapPx = 8,
                boxShadowColorArgb = 0x44000000, boxShadowBlurPx = 6f,
                focusRingColorArgb = 0x440D6EFD, focusRingWidthPx = 4f,
                backdropBlurPx = 4f, placeholderColorArgb = 0xFF888888.toInt(),
                fontSizePx = 14f, fontFamily = "sans-serif", fontWeightNumeric = 600
            )
            val fullPayload = RemoteStylePayload(
                widthPx = 120f, widthPercent = 50f,
                heightPx = 40f, heightPercent = 25f,
                minWidthPx = 20f, minHeightPx = 10f, maxWidthPx = 300f, maxHeightPx = 200f,
                paddingTopPx = 1f, paddingRightPx = 2f, paddingBottomPx = 3f, paddingLeftPx = 4f,
                marginTopPx = 5f, marginRightPx = 6f, marginBottomPx = 7f, marginLeftPx = 8f,
                gapPx = 12f, flexGrow = 1f, flexShrink = 0f,
                flexDirection = FlexDirection.COLUMN.name,
                flexWrap = FlexWrap.WRAP.name,
                justifyContent = JustifyContent.CENTER.name,
                alignItems = AlignItems.CENTER.name,
                alignSelf = AlignSelf.END.name,
                display = CssDisplay.FLEX.name,
                position = CssPosition.RELATIVE.name,
                overflowX = OverflowBehavior.AUTO.name,
                overflowY = OverflowBehavior.HIDDEN.name,
                opacity = 0.9f, zIndex = 5,
                backgroundColorArgb = 0xFF112233.toInt(),
                textColorArgb = 0xFFFFFFFF.toInt(),
                borderColorArgb = 0xFF334455.toInt(),
                borderWidthPx = 1f, borderRadiusPx = 4f, fontSizePx = 15f, fontWeightNumeric = 700,
                textAlign = TextAlignment.CENTER.name,
                bootstrapType = BootstrapType.PRIMARY.name,
                bootstrapSize = BootstrapSize.LG.name,
                bootstrapOutline = true,
                bootstrapDisplay = DisplayMode.FLEX.name,
                bootstrapGap = SpacingScale.S2.name,
                bootstrapPadding = SpacingScale.S3.name,
                bootstrapMargin = SpacingScale.S1.name,
                bootstrapTextAlignment = TextAlignment.CENTER.name,
                styledBaseVisuals = fullSnap,
                styledHoverVisuals = fullSnap,
                styledFocusVisuals = fullSnap,
                styledActiveVisuals = fullSnap,
                styledDisabledVisuals = fullSnap
            )
            val comp = StyledComponent("sc").apply { ensureNativeImpl() }
            RemoteStyleMapper.applyStyleMessage(
                comp,
                RemoteUpdateStyleMessage(
                    componentId = "sc1",
                    customClasses = "a b",
                    visible = true,
                    enabled = true,
                    tooltipText = "tip",
                    attributes = mapOf("data-k" to "v"),
                    stylePayload = fullPayload
                )
            )
            expect(comp.bootstrap.getType()).toEqual(BootstrapType.PRIMARY)
            expect(comp.style.flexGrow).toBe(1f)

            // RemoteMessageCodec round-trip for ALL prop kinds + chrome
            val allPropsMsg = RemoteUpdatePropsMessage(
                componentId = "c1",
                props = listOf(
                    RemotePropEntry.ofNull("n"),
                    RemotePropEntry.ofString("s", "hi"),
                    RemotePropEntry.ofInt("i", 1),
                    RemotePropEntry.ofLong("l", 2L),
                    RemotePropEntry.ofFloat("f", 3.5f),
                    RemotePropEntry.ofDouble("d", 4.5),
                    RemotePropEntry.ofBoolean("b", true),
                    RemotePropEntry.ofBytes("bytes", byteArrayOf(1, 2, 3)),
                    RemotePropEntry.ofStringList("sl", listOf("x", "y")),
                    RemotePropEntry.ofStringPairs("sp", listOf("a" to "b")),
                    RemotePropEntry.ofStringTriples("st", listOf(Triple("a", "b", "c"), Triple("d", "e", null))),
                    RemotePropEntry.ofFloatArray("fa", floatArrayOf(1f, 2f)),
                    RemotePropEntry.ofStringMatrix("sm", listOf(listOf("r1c1", "r1c2")))
                )
            )
            val decodedProps = RemoteMessageCodec.decodeFromFrame(RemoteMessageCodec.encodeToFrame(allPropsMsg, 1L)) as RemoteUpdatePropsMessage
            expect(decodedProps.props.size).toBe(13)

            // RemoteBaseNativeImpl event dispatch
            val srvBridge = W11ServerBridge(caps)
            val native = W11RecordingNativeImpl("n1", srvBridge)
            var clicks = 0; var dbl = 0; var ctxCount = 0
            var down = 0; var move = 0; var up = 0; var enter = 0; var leave = 0
            var wheel = 0; var kd = 0; var ku = 0
            native.setOnClick { clicks++ }
            native.setOnDoubleClick { dbl++ }
            native.setOnContextMenu { ctxCount++ }
            native.setOnPointerDown { down++ }
            native.setOnPointerMove { move++ }
            native.setOnPointerUp { up++ }
            native.setOnPointerEnter { enter++ }
            native.setOnPointerLeave { leave++ }
            native.setOnWheel { wheel++ }
            native.setOnKeyDown { kd++ }
            native.setOnKeyUp { ku++ }

            for (kind in listOf(
                RemoteEventKind.CLICK,
                RemoteEventKind.DOUBLE_CLICK,
                RemoteEventKind.CONTEXT_MENU,
                RemoteEventKind.POINTER_DOWN,
                RemoteEventKind.POINTER_MOVE,
                RemoteEventKind.POINTER_UP,
                RemoteEventKind.POINTER_ENTER,
                RemoteEventKind.POINTER_LEAVE,
                RemoteEventKind.WHEEL,
                RemoteEventKind.KEY_DOWN,
                RemoteEventKind.KEY_UP,
                RemoteEventKind.SCROLL
            )) {
                native.dispatchRemoteEvent(RemoteEventMessage("n1", kind))
            }
            native.dispatchRemoteEvent(RemoteEventMessage("n1", RemoteEventKind.CLICK, stringValue = "hdr-act"))
            expect(clicks).toBe(1)
            expect(dbl).toBe(1)
            expect(ctxCount).toBe(1)
            expect(down + move + up + enter + leave + wheel + kd + ku).toBe(8)
            expect(native.specificEvents.size).toBe(2)

            native.dispose()
            native.dispose()
            native.dispatchRemoteEvent(RemoteEventMessage("n1", RemoteEventKind.CLICK))
            expect(clicks).toBe(1)
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("covers RemoteUiClient titlebar leading/center/trailing components and sendExtensionCommand", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val caps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.Swing,
            viewportWidth = 800,
            viewportHeight = 600,
            titleCapabilities = TitleCapabilities(isSupported = true, defaultControlsPlacement = TitleBarControlsPlacement.TRAILING)
        )
        GenericUI.initialize(RemoteTestRecordingFactory(caps))
        try {
            val ep = "w11-tb-ep"
            var srvSess: com.nexustools.genericui.ext.remote.server.RemoteClientSession? = null
            val server = RemoteUiServer(
                RemoteServerConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = ep, serverName = "W11TB")
            ) {
                object : Fragment() {
                    init {
                        addChild(Button("Lead").apply { id = "lead" })
                    }
                }
            }.apply {
                onClientConnected = { srvSess = it }
            }.start()

            try {
                val client = RemoteUiClient(
                    RemoteConnectConfig(transport = RemoteTransportKind.IN_MEMORY, inMemoryEndpointName = ep),
                    caps
                ).connect()
                // Idempotent connect()
                expect(client.connect()).toBe(client)

                withTimeout(2_000L) {
                    while (srvSess == null || client.componentCount() == 0) delay(10L)
                }
                val frag = RemoteFragment(client = client)
                frag.onCreate(null)
                val someId = client.snapshotComponents().keys.first()
                srvSess!!.send(
                    RemoteWindowChromeMessage(
                        windowId = "app",
                        title = "W11 Chrome",
                        titleBar = RemoteTitleBarSnapshot(
                            controlsPlacement = TitleBarControlsPlacement.LEADING,
                            leadingComponentIds = listOf(someId),
                            centerComponentIds = listOf(someId),
                            trailingComponentIds = listOf(someId)
                        )
                    )
                )
                withTimeout(2_000L) {
                    while (client.latestWindowChrome?.title != "W11 Chrome") delay(10L)
                }
                client.sendExtensionCommand("w11.ext", someId, "cmd".encodeToByteArray())
                client.close(sendGoodbye = false)
            } finally {
                server.close()
            }
        } finally {
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }
}
