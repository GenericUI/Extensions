package com.nexustools.genericui.ext.remote.client

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.dock.DockArea
import com.nexustools.genericui.component.dock.DockGroup
import com.nexustools.genericui.component.dock.DockHeaderAction
import com.nexustools.genericui.component.dock.DockPanel
import com.nexustools.genericui.component.dock.DockWorkspace
import com.nexustools.genericui.component.dock.ToolPalette
import com.nexustools.genericui.component.dock.ToolPaletteItem
import com.nexustools.genericui.component.document.BookContainer
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.Divider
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
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.dock.StudioWindowMode
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.ext.remote.peer.RemoteStyleMapper
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteCreateComponentMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemotePropValueKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Realizes real GenericUI components on the client for every [RemoteComponentKind] and
 * registered companion `:remote` extensions, and forwards UI events back to the server.
 */
object RemoteClientComponentFactory {

    fun createComponent(
        msg: RemoteCreateComponentMessage,
        session: RemoteClientSessionBridge
    ): AbstractComponent? {
        if (msg.kind == RemoteComponentKind.WINDOW) {
            return null
        }
        val component: AbstractComponent = if (msg.kind == RemoteComponentKind.EXTENSION) {
            val extKey = msg.extensionKey ?: return Container("remote-ext-fallback")
            RemoteComponentRegistry.createClientComponent(
                extensionKey = extKey,
                componentId = msg.componentId,
                classPrefix = msg.classPrefix,
                htmlTag = msg.htmlTag,
                initProps = msg.initProps,
                session = session
            ) ?: Container(msg.classPrefix.ifBlank { "remote-ext-fallback" })
        } else {
            instantiateCoreComponent(msg, session)
        }

        wireCoreEvents(msg.componentId, component, session)
        if (msg.initProps.isNotEmpty()) {
            applyProps(msg.componentId, component, msg.initProps, session)
        }
        return component
    }

    private fun instantiateCoreComponent(
        msg: RemoteCreateComponentMessage,
        session: RemoteClientSessionBridge
    ): AbstractComponent {
        val props = msg.initProps.associateBy { it.key }
        fun boolProp(k: String, default: Boolean = false): Boolean = props[k]?.boolValue ?: default

        return when (msg.kind) {
            RemoteComponentKind.MENU_BAR -> MenuBar()
            RemoteComponentKind.MENU -> Menu()
            RemoteComponentKind.MENU_ITEM -> {
                val checked = boolProp("checkable")
                val item = MenuItem(label = "", icon = null, shortcutText = null, checked = checked)
                item.setOnClick {
                    session.sendEvent(RemoteEventMessage(msg.componentId, RemoteEventKind.CLICK))
                }
                item
            }
            RemoteComponentKind.CONTEXT_MENU -> ContextMenu()
            RemoteComponentKind.DOCK_WORKSPACE -> DockWorkspace()
            RemoteComponentKind.DOCK_AREA -> DockArea(DockPosition.RIGHT)
            RemoteComponentKind.DOCK_GROUP -> DockGroup()
            RemoteComponentKind.DOCK_PANEL -> DockPanel(panelId = msg.componentId).also { panel ->
                panel.onCollapsedChanged = { collapsed ->
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.PANEL_COLLAPSED_CHANGED,
                            boolValue = collapsed
                        )
                    )
                }
            }
            RemoteComponentKind.DOCK_WINDOW -> Container("dock-window")
            RemoteComponentKind.TOOL_PALETTE -> ToolPalette().also { palette ->
                palette.onToolSelected = { toolId ->
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.TOOL_SELECTED,
                            stringValue = toolId
                        )
                    )
                }
            }
            RemoteComponentKind.CONTAINER -> Container(classPrefix = msg.classPrefix.ifBlank { "container" }).also {
                if (msg.htmlTag.isNotBlank()) it.htmlTag = msg.htmlTag
            }
            RemoteComponentKind.STYLED_CONTAINER -> StyledContainer(
                classPrefix = msg.classPrefix.ifBlank { "styled-container" },
                tagName = msg.htmlTag.ifBlank { "genericui:styled-container" }
            )
            RemoteComponentKind.STYLED_COMPONENT -> StyledComponent(
                classPrefix = msg.classPrefix.ifBlank { StyledComponent.DEFAULT_CLASS_PREFIX },
                tagName = msg.htmlTag.ifBlank { StyledComponent.DEFAULT_TAG_NAME }
            )
            RemoteComponentKind.BOOK_CONTAINER -> BookContainer()
            RemoteComponentKind.SCROLL_VIEW -> ScrollView().also {
                if (msg.htmlTag.isNotBlank()) it.htmlTag = msg.htmlTag
            }
            RemoteComponentKind.DIVIDER -> Divider()
            RemoteComponentKind.TEXT -> Text(
                text = "",
                paragraph = msg.htmlTag.equals("p", ignoreCase = true),
                classPrefix = msg.classPrefix
            ).also {
                if (msg.htmlTag.isNotBlank()) it.htmlTag = msg.htmlTag
            }
            RemoteComponentKind.MARKDOWN_VIEW -> MarkdownView()
            RemoteComponentKind.IMAGE -> Image(src = "", placeholder = "")
            RemoteComponentKind.TABLE -> Table()
            RemoteComponentKind.BUTTON -> Button(text = "", classPrefix = msg.classPrefix.ifBlank { "btn" })
            RemoteComponentKind.STYLED_BUTTON -> StyledButton(
                text = "",
                styledClassPrefix = msg.classPrefix.ifBlank { "styled-btn" }
            )
            RemoteComponentKind.DROPDOWN -> DropdownButton().also { dd ->
                dd.onItemSelected = { id ->
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.DROPDOWN_ITEM_SELECTED,
                            stringValue = id
                        )
                    )
                }
            }
            RemoteComponentKind.TEXT_INPUT -> TextField(
                multilineMode = boolProp("multiline"),
                passwordMode = boolProp("passwordMode")
            )
            RemoteComponentKind.STYLED_TEXT_INPUT -> StyledTextField(
                multilineMode = boolProp("multiline"),
                passwordMode = boolProp("passwordMode"),
                styledClassPrefix = msg.classPrefix.ifBlank { "styled-textfield" }
            )
            RemoteComponentKind.SELECT -> Select()
            RemoteComponentKind.CHECKBOX -> CheckBox(
                switchStyle = boolProp("switchStyle"),
                radioStyle = boolProp("radioStyle")
            )
            RemoteComponentKind.RANGE_SLIDER -> RangeSlider()
            RemoteComponentKind.TAB -> Tab(tabId = msg.componentId).also { tab ->
                tab.onCloseRequested = {
                    session.sendEvent(
                        RemoteEventMessage(msg.componentId, RemoteEventKind.TAB_CLOSE_CLICKED)
                    )
                    false
                }
            }
            RemoteComponentKind.TAB_CONTAINER -> TabContainer().also { tc ->
                tc.onTabSelected = { idx ->
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.TAB_SELECTED,
                            intValue = idx
                        )
                    )
                }
                tc.onTabCloseRequested = { entry ->
                    val idx = tc.tabs.indexOfFirst { it === entry }
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.TAB_CLOSE_REQUESTED,
                            intValue = idx.coerceAtLeast(0)
                        )
                    )
                    false
                }
            }
            RemoteComponentKind.NAVBAR -> Navbar()
            RemoteComponentKind.BOTTOM_NAVIGATION_BAR -> BottomNavigationBar().also { bnav ->
                bnav.onItemSelected = { id ->
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.BOTTOM_NAV_ITEM_SELECTED,
                            stringValue = id
                        )
                    )
                }
            }
            RemoteComponentKind.PROGRESS_BAR -> ProgressBar()
            RemoteComponentKind.SPINNER -> Spinner()
            RemoteComponentKind.POPOVER -> Popover()
            RemoteComponentKind.DIALOG_WINDOW -> DialogWindow().also { dlg ->
                dlg.onCloseHandler = {
                    session.sendEvent(
                        RemoteEventMessage(msg.componentId, RemoteEventKind.DIALOG_CLOSED)
                    )
                }
            }
            RemoteComponentKind.LAZY_LIST -> LazyList()
            RemoteComponentKind.LAZY_GRID -> LazyGrid()
            RemoteComponentKind.TREE_VIEW -> TreeView<Any?>().also { tv ->
                tv.onNodeSelected = { node ->
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.TREE_NODE_SELECTED,
                            stringValue = node.id
                        )
                    )
                }
                tv.onNodeDoubleClicked = { node ->
                    session.sendEvent(
                        RemoteEventMessage(
                            componentId = msg.componentId,
                            eventKind = RemoteEventKind.TREE_NODE_DOUBLE_CLICKED,
                            stringValue = node.id
                        )
                    )
                }
            }
            RemoteComponentKind.WINDOW,
            RemoteComponentKind.EXTENSION -> Container("remote-fallback")
        }
    }

    private fun wireCoreEvents(
        componentId: String,
        component: AbstractComponent,
        session: RemoteClientSessionBridge
    ) {
        if (component !is MenuItem) {
            component.setOnClick {
                session.sendEvent(RemoteEventMessage(componentId, RemoteEventKind.CLICK))
            }
        }
        component.setOnDoubleClick {
            session.sendEvent(RemoteEventMessage(componentId, RemoteEventKind.DOUBLE_CLICK))
        }
        if (component is TextField) {
            component.onValueChanged = { next ->
                session.sendEvent(
                    RemoteEventMessage(
                        componentId = componentId,
                        eventKind = RemoteEventKind.VALUE_CHANGED,
                        stringValue = next
                    )
                )
            }
            component.onSubmit = { next ->
                session.sendEvent(
                    RemoteEventMessage(
                        componentId = componentId,
                        eventKind = RemoteEventKind.SUBMIT,
                        stringValue = next
                    )
                )
            }
        }
        if (component is CheckBox) {
            component.onCheckedChanged = { checked ->
                session.sendEvent(
                    RemoteEventMessage(
                        componentId = componentId,
                        eventKind = RemoteEventKind.CHECKED_CHANGED,
                        boolValue = checked
                    )
                )
            }
        }
        if (component is Select) {
            component.onSelectionChanged = { selected ->
                session.sendEvent(
                    RemoteEventMessage(
                        componentId = componentId,
                        eventKind = RemoteEventKind.SELECTION_CHANGED,
                        stringValue = selected
                    )
                )
            }
        }
        if (component is RangeSlider) {
            component.onValueChanged = { next ->
                session.sendEvent(
                    RemoteEventMessage(
                        componentId = componentId,
                        eventKind = RemoteEventKind.SLIDER_VALUE_CHANGED,
                        doubleValue = next
                    )
                )
            }
        }
    }

    fun applyProps(
        componentId: String,
        component: AbstractComponent,
        props: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ) {
        if (RemoteComponentRegistry.applyClientProps(componentId, component, props, session)) {
            return
        }
        for (prop in props) {
            applySingleProp(componentId, component, prop, session)
        }
    }

    private fun applySingleProp(
        componentId: String,
        component: AbstractComponent,
        prop: RemotePropEntry,
        session: RemoteClientSessionBridge
    ) {
        when (component) {
            is Text -> when (prop.key) {
                "text" -> component.text = prop.stringValue ?: ""
                "maxLines" -> component.maxLines = if (prop.kind.code == 0.toByte()) null else prop.intValue
            }
            is MarkdownView -> if (prop.key == "markdown") component.markdown = prop.stringValue ?: ""
            is Image -> when (prop.key) {
                "sourceUrl" -> component.sourceUrl = prop.stringValue
                "imageBufferPng" -> {
                    val bytes = prop.bytesValue
                    if (prop.kind == RemotePropValueKind.NULL || bytes == null || bytes.isEmpty()) {
                        component.sourceUrl = null
                    } else {
                        component.setImageBuffer(LibPngCodec.decode(bytes))
                    }
                }
                "placeholderUrl" -> component.placeholderUrl = prop.stringValue
                "fallbackText" -> component.fallbackText = prop.stringValue
                "objectFit" -> prop.stringValue?.let { n -> ObjectFit.entries.firstOrNull { it.name == n }?.let { component.objectFit = it } }
                "antialiasing" -> component.antialiasing = prop.boolValue
                "tintColorArgb" -> component.tintColor = if (prop.kind.code == 0.toByte()) null else argbToRgba(prop.intValue)
                "tintMode" -> prop.stringValue?.let { n -> ImageTintMode.entries.firstOrNull { it.name == n }?.let { component.tintMode = it } }
            }
            is Table -> when (prop.key) {
                "headers" -> {
                    val cols = (prop.stringListValue ?: emptyList()).mapIndexed { idx, header ->
                        TableColumn(id = "col_$idx", headerText = header)
                    }
                    component.setColumns(cols)
                }
                "rows" -> {
                    val rows = (prop.stringMatrixValue ?: emptyList()).mapIndexed { rIdx, rowCells ->
                        TableRow(id = "row_$rIdx", cells = rowCells.map { TableCell(it) })
                    }
                    component.setRows(rows)
                }
                "striped" -> component.isStriped = prop.boolValue
                "hoverable" -> component.isHoverable = prop.boolValue
                "columnWeights" -> prop.floatArrayValue?.let { component.setColumnWeights(*it) }
            }
            is Button -> when (prop.key) {
                "text" -> component.text = prop.stringValue ?: ""
                "icon" -> {
                    component.icon = prop.stringValue
                    (component.nativeImpl as? ButtonNativeImpl<*>)?.setIcon(prop.stringValue)
                }
            }
            is DropdownButton -> when (prop.key) {
                "label" -> component.label = prop.stringValue ?: ""
                "items" -> component.setItems(prop.stringPairListValue ?: emptyList())
            }
            is TextField -> when (prop.key) {
                "value" -> if (component.value != (prop.stringValue ?: "")) component.value = prop.stringValue ?: ""
                "placeholder" -> component.placeholder = prop.stringValue ?: ""
                "label" -> component.label = prop.stringValue
                "readOnly" -> component.isReadOnly = prop.boolValue
                "passwordMode" -> (component.nativeImpl as? TextInputNativeImpl<*>)?.setPasswordMode(prop.boolValue)
                "multiline" -> (component.nativeImpl as? TextInputNativeImpl<*>)?.setMultiline(prop.boolValue)
            }
            is Select -> when (prop.key) {
                "options" -> component.setOptions((prop.stringPairListValue ?: emptyList()).map { SelectOption(it.first, it.second) })
                "selectedValue" -> component.selectedValue = prop.stringValue
            }
            is CheckBox -> when (prop.key) {
                "label" -> component.label = prop.stringValue ?: ""
                "checked" -> if (component.isChecked != prop.boolValue) component.isChecked = prop.boolValue
            }
            is RangeSlider -> when (prop.key) {
                "value" -> component.value = prop.doubleValue
            }
            is ProgressBar -> when (prop.key) {
                "progress" -> component.progress = prop.floatValue
                "indeterminate" -> component.isIndeterminate = prop.boolValue
                "busy" -> component.isBusy = prop.boolValue
                "label" -> component.label = prop.stringValue
            }
            is Spinner -> when (prop.key) {
                "growStyle" -> component.growStyle = prop.boolValue
                "label" -> component.label = prop.stringValue
            }
            is Menu -> when (prop.key) {
                "label" -> component.setLabel(prop.stringValue ?: "")
                "icon" -> component.setIcon(prop.stringValue)
            }
            is MenuItem -> when (prop.key) {
                "label" -> component.setLabel(prop.stringValue ?: "")
                "icon" -> component.setIcon(prop.stringValue)
                "shortcutText" -> component.setShortcut(prop.stringValue?.let { KeyShortcut.parse(it) })
                "checked" -> component.setChecked(prop.boolValue)
            }
            is Navbar -> when (prop.key) {
                "brandTitle" -> component.brandTitle = prop.stringValue ?: ""
                "brandIcon" -> component.brandIcon = prop.stringValue
                "showBrand" -> component.showBrand = if (prop.kind.code == 0.toByte()) null else prop.boolValue
            }
            is BottomNavigationBar -> when (prop.key) {
                "items" -> component.setItems(prop.stringTriplesSafe())
                "selectedItemId" -> prop.stringValue?.let { component.selectedItemId = it }
            }
            is Tab -> when (prop.key) {
                "title" -> component.title = prop.stringValue ?: ""
                "icon" -> component.icon = prop.stringValue
                "tooltip" -> component.tooltip = prop.stringValue
                "closable" -> component.isCloseable = prop.boolValue
                "dirty" -> component.isDirty = prop.boolValue
                "iconSizePx" -> component.iconSizePx = prop.intValue
                "iconPlacement" -> prop.stringValue?.let { n -> TabIconPlacement.entries.firstOrNull { it.name == n }?.let { component.iconPlacement = it } }
                "tintToTheme" -> component.tintImageToTheme = prop.boolValue
            }
            is TabContainer -> when (prop.key) {
                "tabPosition" -> prop.stringValue?.let { n -> TabPosition.entries.firstOrNull { it.name == n }?.let { component.tabPosition = it } }
                "tabBarStyle" -> prop.stringValue?.let { n -> TabBarStyle.entries.firstOrNull { it.name == n }?.let { component.tabBarStyle = it } }
                "selectedTabIndex" -> component.selectedIndex = prop.intValue
            }
            is DockPanel -> when (prop.key) {
                "title" -> component.title = prop.stringValue ?: ""
                "icon" -> component.iconSvgOrPath = prop.stringValue
                "collapsed" -> component.isCollapsed = prop.boolValue
                "floating" -> component.setFloating(prop.boolValue)
                "headerActions" -> {
                    val existingIds = component.headerActions.map { it.id }.toSet()
                    val actions = prop.stringTriplesSafe().map { (id, label, icon) ->
                        DockHeaderAction(id = id, label = label, iconSvgOrPath = icon) {
                            session.sendEvent(
                                RemoteEventMessage(
                                    componentId = componentId,
                                    eventKind = RemoteEventKind.CLICK,
                                    stringValue = id
                                )
                            )
                        }
                    }
                    for (action in actions) {
                        if (action.id !in existingIds) {
                            component.addHeaderAction(action)
                        }
                    }
                }
            }
            is DockArea -> when (prop.key) {
                "collapsed" -> component.isCollapsed = prop.boolValue
            }
            is DockGroup -> when (prop.key) {
                "groupMode" -> prop.stringValue?.let { n -> DockGroupMode.entries.firstOrNull { it.name == n }?.let { component.mode = it } }
                "activePanelIndex" -> component.activePanelIndex = prop.intValue
            }
            is DockWorkspace -> when (prop.key) {
                "windowMode" -> prop.stringValue?.let { n -> StudioWindowMode.entries.firstOrNull { it.name == n }?.let { component.windowMode = it } }
            }
            is ToolPalette -> when (prop.key) {
                "columns" -> component.columns = prop.intValue.coerceAtLeast(1)
                "tools" -> component.setTools(prop.stringTriplesSafe().map { (id, name, icon) -> ToolPaletteItem(id, name, icon ?: "") })
                "activeToolId" -> component.activeToolId = prop.stringValue
                "foregroundColorArgb" -> component.foregroundColor = argbToRgba(prop.intValue)
                "backgroundColorArgb" -> component.backgroundColor = argbToRgba(prop.intValue)
            }
            is ScrollView -> when (prop.key) {
                "scrollToBottom" -> if (prop.boolValue) (component.nativeImpl as? ScrollViewNativeImpl<*>)?.scrollToBottom()
            }
            is BookContainer -> when (prop.key) {
                "documentTitle" -> component.documentTitle = prop.stringValue ?: ""
            }
            is Popover -> when (prop.key) {
                "title" -> component.title = prop.stringValue
                "placement" -> prop.stringValue?.let { n -> Placement.entries.firstOrNull { it.name == n }?.let { component.placement = it } }
                "popupVisible" -> if (!prop.boolValue) component.hide()
            }
            is DialogWindow -> when (prop.key) {
                "title" -> component.title = prop.stringValue ?: ""
                "modal" -> component.isModal = prop.boolValue
                "fullscreen" -> component.isFullscreen = prop.boolValue
                "closable" -> component.isClosable = prop.boolValue
                "dismissOnBackdropClick" -> component.dismissOnBackdropClick = prop.boolValue
                "presentationStyle" -> prop.stringValue?.let { n -> DialogPresentationStyle.entries.firstOrNull { it.name == n }?.let { component.presentationStyle = it } }
                "dialogOpen" -> if (!prop.boolValue) component.close()
            }
            is LazyList -> when (prop.key) {
                "orientation" -> prop.stringValue?.let { n -> Orientation.entries.firstOrNull { it.name == n }?.let { component.orientation = it } }
            }
            is LazyGrid -> when (prop.key) {
                "columns" -> component.columns = prop.intValue.coerceAtLeast(1)
                "minColumnWidthPx" -> component.minColumnWidthPx = prop.intValue.coerceAtLeast(0)
            }
            is TreeView<*> -> when (prop.key) {
                "selectedNodeId" -> component.selectedNodeId = prop.stringValue
                "treeNodes" -> {
                    @Suppress("UNCHECKED_CAST")
                    val typedTree = component as TreeView<Any?>
                    val built = rebuildTreeNodes(prop.stringTriplesSafe())
                    typedTree.setRootNodes(built)
                }
            }
            is Container -> when (prop.key) {
                "ownerWindowId" -> {
                    val ownerId = prop.stringValue
                    if (ownerId != null) {
                        component.setAttribute("data-owner-window-id", ownerId)
                    } else {
                        component.removeAttribute("data-owner-window-id")
                    }
                }
            }
        }
    }

    private fun RemotePropEntry.stringTriplesSafe(): List<Triple<String, String, String?>> =
        stringTripleListValue ?: emptyList()

    private fun rebuildTreeNodes(encoded: List<Triple<String, String, String?>>): List<TreeNode<Any?>> {
        val byId = linkedMapOf<String, TreeNode<Any?>>()
        val parentIds = linkedMapOf<String, String>()
        val roots = mutableListOf<TreeNode<Any?>>()
        for ((id, label, meta) in encoded) {
            val parts = (meta ?: "").split('|')
            val parentId = parts.getOrElse(0) { "" }
            val expanded = parts.getOrElse(1) { "0" } == "1"
            val icon = parts.getOrElse(2) { "" }.ifEmpty { null }
            val node = TreeNode<Any?>(id = id, label = label, iconSvgOrPath = icon, isExpanded = expanded)
            byId[id] = node
            parentIds[id] = parentId
        }
        for ((id, node) in byId) {
            val pid = parentIds[id].orEmpty()
            val parent = if (pid.isEmpty()) null else byId[pid]
            if (parent != null) {
                parent.children.add(node)
            } else {
                roots.add(node)
            }
        }
        return roots
    }

    fun applyStyle(component: AbstractComponent, msg: RemoteUpdateStyleMessage) {
        RemoteStyleMapper.applyStyleMessage(component, msg)
    }

    fun applyTreeMutation(
        msg: RemoteTreeMutationMessage,
        components: Map<String, AbstractComponent>,
        onAttachRoot: (AbstractComponent) -> Unit
    ) {
        if (msg.mutationKind == RemoteTreeMutationKind.ATTACH_ROOT) {
            val root = msg.childId?.let { components[it] } ?: return
            onAttachRoot(root)
            return
        }
        val parent = components[msg.parentId] ?: return
        val child = msg.childId?.let { components[it] }
        when (msg.mutationKind) {
            RemoteTreeMutationKind.ADD_CHILD -> {
                if (parent is AbstractContainer && child != null) {
                    if (child.parent !== parent) {
                        if (msg.index in 0..parent.children.size) {
                            parent.addChild(child, msg.index)
                        } else {
                            parent.addChild(child)
                        }
                    }
                }
            }
            RemoteTreeMutationKind.REMOVE_CHILD -> {
                if (parent is AbstractContainer && child != null) {
                    parent.removeChild(child)
                }
            }
            RemoteTreeMutationKind.CLEAR_CHILDREN -> {
                if (parent is AbstractContainer) {
                    parent.clearChildren()
                }
            }
            RemoteTreeMutationKind.ADD_TAB -> {
                if (parent is TabContainer && child != null) {
                    val tabComp = msg.extraId?.let { components[it] as? Tab }
                    if (tabComp != null) {
                        parent.addTab(tabComp, child)
                    } else {
                        parent.addTab(msg.extraId ?: "Tab", child)
                    }
                }
            }
            RemoteTreeMutationKind.REMOVE_TAB -> {
                if (parent is TabContainer && msg.index >= 0) {
                    parent.removeTabAt(msg.index)
                }
            }
            RemoteTreeMutationKind.SET_CENTRAL_DOCUMENT -> {
                if (parent is DockWorkspace && child != null) {
                    (parent.nativeImpl as? DockWorkspaceNativeImpl<*>)?.setCentralDocumentNative(child.nativeImpl)
                }
            }
            RemoteTreeMutationKind.ATTACH_DOCK_AREA -> {
                if (parent is DockWorkspace && child is DockArea) {
                    val pos = msg.extraId?.let { n -> DockPosition.entries.firstOrNull { it.name == n } } ?: child.position
                    parent.attachDockArea(pos, child)
                }
            }
            RemoteTreeMutationKind.SET_CUSTOM_TAB_HEADER -> {
                if (parent is Tab) {
                    parent.customComponent = child
                }
            }
            RemoteTreeMutationKind.DISPOSE,
            RemoteTreeMutationKind.ATTACH_ROOT -> Unit
        }
    }

    private fun argbToRgba(argb: Int): RgbaColor = RgbaColor(
        r = (argb ushr 16) and 0xFF,
        g = (argb ushr 8) and 0xFF,
        b = argb and 0xFF,
        a = (argb ushr 24) and 0xFF
    )
}
