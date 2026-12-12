@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.dock.DockHeaderAction
import com.nexustools.genericui.component.dock.ToolPaletteItem
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.remote.peer.RemoteBookContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteBottomNavigationBarNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDialogWindowNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDockPanelNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteDropdownNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteLazyGridNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteLazyListNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.peer.RemoteProgressBarNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteRangeSliderNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyledButtonNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyledComponentNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteStyledTextInputNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTabNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTableNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteToolPaletteNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteTreeViewNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteWindowNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdatePropsMessage
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.concurrent.atomics.AtomicInt

private class PeerTestSessionBridge : RemoteServerSessionBridge {
    private val seq = AtomicInt(1)
    override val sessionId: String = "peer-test"
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot()
    val sentMessages = mutableListOf<RemoteMessage>()
    val listeners = linkedMapOf<String, (RemoteEventMessage) -> Unit>()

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
        sentMessages.add(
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

    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
}

@JestSuite
val remoteServerPeersCoverageSuite: JestSuiteNode = jestSuite("RemoteServerPeersCoverageTest") {

    it("exercises Tab, DockPanel, ToolPalette, DialogWindow, TreeView, LazyList, LazyGrid, BookContainer, Table, and Styled server peers") {
        val session = PeerTestSessionBridge()
        val factory = RemoteNativeFactory(session)
        val win = factory.createWindow() as RemoteWindowNativeImpl

        // RemoteTabNativeImpl
        val tab = factory.createTab(closable = true) as RemoteTabNativeImpl
        val customHdr = factory.createContainer("hdr") as RemoteContainerNativeImpl
        tab.setTabIdNative("t1")
        tab.setTitleNative("Main")
        tab.setIconNative("ic_tab")
        tab.setIconSizePxNative(18)
        tab.setIconPlacementNative(TabIconPlacement.START)
        tab.setTintImageToThemeNative(true)
        tab.setTooltipNative("Tab tooltip")
        tab.setClosableNative(false)
        tab.setDirtyNative(true)
        tab.setPinnedNative(true)
        tab.setEditableNative(true)
        tab.setBadgeNative("3", "bg-primary")
        tab.setSelectedNative(true)
        tab.setCustomHeaderComponentNative(customHdr)
        var tabClosed = false
        tab.setOnCloseClicked { tabClosed = true }
        tab.dispatchRemoteEvent(RemoteEventMessage(tab.componentId, RemoteEventKind.TAB_CLOSE_CLICKED))
        expect(tabClosed).toBe(true)

        // RemoteDockPanelNativeImpl
        val dockPanel = factory.createDockPanel() as RemoteDockPanelNativeImpl
        var actionClicked = 0
        var panelCollapsed: Boolean? = null
        dockPanel.setTitle("Inspector")
        expect(dockPanel.getTitle()).toBe("Inspector")
        dockPanel.setIcon("ic_insp")
        dockPanel.setCollapsed(true)
        expect(dockPanel.isCollapsed()).toBe(true)
        dockPanel.setFloating(true)
        expect(dockPanel.isFloating()).toBe(true)
        dockPanel.setOnCollapsedChanged { panelCollapsed = it }
        dockPanel.setHeaderActions(listOf(DockHeaderAction("a1", "Refresh", "ref.svg") { actionClicked++ }))
        expect(dockPanel.getHeaderActions().size).toBe(1)
        val tb = TitleBar()
        dockPanel.applyTitleBarInstructions(tb)
        expect(dockPanel.getTitleBarInstructions() === tb).toBe(true)
        dockPanel.dispatchRemoteEvent(RemoteEventMessage(dockPanel.componentId, RemoteEventKind.PANEL_COLLAPSED_CHANGED, boolValue = false))
        dockPanel.dispatchRemoteEvent(RemoteEventMessage(dockPanel.componentId, RemoteEventKind.CLICK, stringValue = "a1"))
        expect(panelCollapsed).toBe(false)
        expect(actionClicked).toBe(1)

        // RemoteToolPaletteNativeImpl
        val palette = factory.createToolPalette() as RemoteToolPaletteNativeImpl
        var selectedTool = ""
        var colorsSwapped = false
        palette.setColumns(3)
        palette.setTools(listOf(ToolPaletteItem("brush", "Brush", "brush.svg")), "brush")
        palette.setActiveToolId("brush")
        palette.setForegroundColor(RgbaColor.RED)
        palette.setBackgroundColor(RgbaColor.WHITE)
        palette.setOnToolSelected { selectedTool = it }
        palette.setOnColorsSwapped { _, _ -> colorsSwapped = true }
        palette.dispatchRemoteEvent(RemoteEventMessage(palette.componentId, RemoteEventKind.TOOL_SELECTED, stringValue = "brush"))
        palette.dispatchRemoteEvent(RemoteEventMessage(palette.componentId, RemoteEventKind.COLORS_SWAPPED))
        expect(selectedTool).toBe("brush")
        expect(colorsSwapped).toBe(true)

        // RemoteDialogWindowNativeImpl
        val dialog = factory.createDialogWindow() as RemoteDialogWindowNativeImpl
        var dlgClosed = false
        dialog.setTitle("Confirm")
        expect(dialog.getTitle()).toBe("Confirm")
        dialog.setPresentationStyle(DialogPresentationStyle.MODAL_CENTERED)
        expect(dialog.getPresentationStyle()).toBe(DialogPresentationStyle.MODAL_CENTERED)
        dialog.setModal(true)
        dialog.setFullscreen(false)
        dialog.setClosable(true)
        dialog.setDismissOnBackdropClick(true)
        dialog.setBounds(10, 20, 400, 300)
        dialog.setOnDialogClosed { dlgClosed = true }
        dialog.showDialog(win)
        dialog.closeDialog()
        dialog.dispatchRemoteEvent(RemoteEventMessage(dialog.componentId, RemoteEventKind.DIALOG_CLOSED))
        expect(dlgClosed).toBe(true)

        // RemoteTreeViewNativeImpl
        val tree = factory.createTreeView() as RemoteTreeViewNativeImpl
        var selectedTreeNodeId = ""
        val rootNode = TreeNode(id = "r1", data = "Root", label = "Root", children = mutableListOf(TreeNode("c1", "Child", "Child")))
        tree.setRootNodes(listOf(rootNode))
        tree.setSelectedNodeId("c1")
        tree.setEstimatedRowHeight(28f, 3)
        tree.setOnNodeSelected { selectedTreeNodeId = it.id }
        tree.setOnNodeDoubleClicked {}
        tree.setOnNodeContextMenu { _, _, _ -> }
        tree.setOnViewportScrollChanged { _, _ -> }
        tree.dispatchRemoteEvent(RemoteEventMessage(tree.componentId, RemoteEventKind.TREE_NODE_SELECTED, stringValue = "c1"))
        expect(selectedTreeNodeId).toBe("c1")

        // RemoteLazyListNativeImpl & RemoteLazyGridNativeImpl
        val lazyList = factory.createLazyList() as RemoteLazyListNativeImpl
        lazyList.setOrientation(Orientation.VERTICAL)
        lazyList.setItemCount(2) { factory.createContainer("row-$it") }
        lazyList.scrollToIndex(1)
        lazyList.setEstimatedItemExtent(48f, 4)
        lazyList.updateViewportMetrics(
            scrollOffsetPx = 0f,
            viewportExtentPx = 300f,
            firstActiveIndex = 0,
            lastActiveIndex = 5,
            leadingSpacerPx = 0f,
            trailingSpacerPx = 180f,
            totalContentExtentPx = 480f
        )
        lazyList.setOnViewportScrollChanged { _, _ -> }

        val lazyGrid = factory.createLazyGrid() as RemoteLazyGridNativeImpl
        lazyGrid.setColumns(3)
        lazyGrid.setMinColumnWidthPx(120)
        lazyGrid.setItemCount(2) { factory.createContainer("cell-$it") }
        lazyGrid.scrollToIndex(0)
        lazyGrid.setEstimatedRowExtent(100f, 2)
        lazyGrid.updateViewportMetrics(
            scrollOffsetPx = 0f,
            viewportExtentPx = 300f,
            firstActiveIndex = 0,
            lastActiveIndex = 5,
            leadingSpacerPx = 0f,
            trailingSpacerPx = 300f,
            totalContentExtentPx = 600f
        )
        lazyGrid.setOnViewportScrollChanged { _, _ -> }

        // RemoteBookContainerNativeImpl, Table, Dropdown, RangeSlider, BottomNav, ProgressBar
        val book = factory.createBookContainer() as RemoteBookContainerNativeImpl
        book.setPageSize(PrintPageSize.A4, PrintPageOrientation.PORTRAIT, 12f)
        book.setDocumentTitle("Doc")
        book.printBook(documentTitle = "Doc", pageSize = PrintPageSize.A4, orientation = PrintPageOrientation.PORTRAIT, marginMm = 12f)

        val table = factory.createTable() as RemoteTableNativeImpl
        table.setHeaders(listOf("A", "B"))
        table.setRows(listOf(listOf("1", "2")))
        table.setStriped(true)
        table.setHoverable(true)
        table.setColumnWeights(floatArrayOf(1f, 2f))

        val dd = factory.createDropdown() as RemoteDropdownNativeImpl
        var ddItem = ""
        dd.setLabel("Menu")
        dd.setItems(listOf("k" to "V"))
        dd.setOnItemSelected { ddItem = it }
        dd.setOnPrimaryAction {}
        dd.dispatchRemoteEvent(RemoteEventMessage(dd.componentId, RemoteEventKind.DROPDOWN_ITEM_SELECTED, stringValue = "k"))
        expect(ddItem).toBe("k")

        val rs = factory.createRangeSlider() as RemoteRangeSliderNativeImpl
        rs.setRange(0.0, 100.0, 1.0)
        rs.setValue(42.0)
        expect(rs.getValue()).toBe(42.0)

        val bnav = factory.createBottomNavigationBar() as RemoteBottomNavigationBarNativeImpl
        bnav.setItems(listOf(Triple("home", "Home", "ico")))
        bnav.setSelectedItemId("home")
        expect(bnav.getSelectedItemId()).toBe("home")
        bnav.setOnItemSelected {}

        val pb = factory.createProgressBar() as RemoteProgressBarNativeImpl
        pb.setProgress(0.75f)
        pb.setIndeterminate(false)
        pb.setBusy(true)
        pb.setLabel("75%")

        // Styled peers
        val spec = StyledVisualSpec(backgroundColor = RgbaColor.BLUE, textColor = RgbaColor.WHITE)
        val sbtn = factory.createStyledButton("sbtn") as RemoteStyledButtonNativeImpl
        sbtn.setBaseVisuals(spec); sbtn.setHoverVisuals(spec); sbtn.setFocusVisuals(spec); sbtn.setActiveVisuals(spec); sbtn.setDisabledVisuals(spec)
        expect(sbtn.getBaseVisuals()).toEqual(spec)

        val stxt = factory.createStyledTextInput(false, "stxt") as RemoteStyledTextInputNativeImpl
        stxt.setBaseVisuals(spec); stxt.setHoverVisuals(spec); stxt.setFocusVisuals(spec); stxt.setActiveVisuals(spec); stxt.setDisabledVisuals(spec)
        expect(stxt.getHoverVisuals()).toEqual(spec)

        val scmp = factory.createStyledComponent("scmp", "div") as RemoteStyledComponentNativeImpl
        scmp.setStyledVisuals(spec); scmp.setHoverVisuals(spec); scmp.setFocusVisuals(spec); scmp.setActiveVisuals(spec); scmp.setDisabledVisuals(spec)
        expect(scmp.getStyledVisuals()).toEqual(spec)
        expect(scmp.getDisabledVisuals()).toEqual(spec)

        expect(session.sentMessages.filterIsInstance<RemoteUpdatePropsMessage>().isNotEmpty()).toBe(true)
    }
}
