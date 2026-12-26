package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockGroupNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockPanelNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl
import com.nexustools.genericui.nativeimpl.dock.ToolPaletteNativeImpl
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.ProgressBarNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.SpinnerNativeImpl
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl
import com.nexustools.genericui.nativeimpl.form.RangeSliderNativeImpl
import com.nexustools.genericui.nativeimpl.form.SelectNativeImpl
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyGridNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyListNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.TreeViewNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.window.TitleCapabilities

/**
 * Complete server-side [NativeFactory] mirroring the connected client's [BackendTarget] and
 * negotiated [TitleCapabilities] across all 43 core UI widget types plus registered companion
 * `:remote` extension widgets via [RemoteComponentRegistry].
 */
class RemoteNativeFactory(
    val session: RemoteServerSessionBridge
) : NativeFactory {

    override val backendTarget: BackendTarget
        get() = session.clientCapabilities.backendTarget

    override val backendName: String
        get() = "Remote (${session.clientCapabilities.backendTarget.displayName})"

    override val defaultTitleCapabilities: TitleCapabilities
        get() = session.clientCapabilities.titleCapabilities

    override val supportsMultipleWindows: Boolean
        get() = session.clientCapabilities.supportsMultipleWindows

    override val supportsSystemMenuBar: Boolean
        get() = session.clientCapabilities.supportsSystemMenuBar

    override val supportsSystemApplicationMenu: Boolean
        get() = false

    override val supportsSystemTray: Boolean
        get() = false

    override val supportsScreenWakeLock: Boolean
        get() = false

    override val supportsClipboardService: Boolean
        get() = false

    override val supportsDirectorySelection: Boolean
        get() = false

    override val supportsDirectFileSystemAccess: Boolean
        get() = false

    override val isSplashScreenSupported: Boolean
        get() = false

    override val displayDensityScale: Float
        get() = session.clientCapabilities.displayDensityScale

    override val ignoresAestheticStylesOnStandardComponents: Boolean
        get() = !backendTarget.isBrowser

    private fun nextId(prefix: String): String = session.allocateComponentId(prefix)

    override fun createApplication(): ApplicationNativeImpl<*> =
        RemoteApplicationNativeImpl(session)

    override fun createWindow(): WindowNativeImpl<*> =
        RemoteWindowNativeImpl(nextId("win"), session)

    override fun createMenuBar(): MenuBarNativeImpl<*> =
        RemoteComponentPeer(
            componentId = nextId("menubar"),
            kind = RemoteComponentKind.MENU_BAR,
            componentClassPrefix = "navbar-nav",
            htmlTag = "genericui:menubar",
            session = session
        )

    override fun createMenu(): MenuNativeImpl<*> =
        RemoteMenuNativeImpl(nextId("menu"), session)

    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> =
        RemoteMenuItemNativeImpl(nextId("menuitem"), checkable, radio, session)

    override fun createContextMenu(): ContextMenuNativeImpl<*> =
        RemoteContextMenuNativeImpl(nextId("ctxmenu"), session)

    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> =
        RemoteDockWorkspaceNativeImpl(nextId("dockws"), session)

    override fun createDockArea(): DockAreaNativeImpl<*> =
        RemoteDockAreaNativeImpl(nextId("dockarea"), session)

    override fun createDockGroup(): DockGroupNativeImpl<*> =
        RemoteDockGroupNativeImpl(nextId("dockgrp"), session)

    override fun createDockPanel(): DockPanelNativeImpl<*> =
        RemoteDockPanelNativeImpl(nextId("dockpanel"), session)

    override fun createDockWindow(): DockWindowNativeImpl<*> =
        RemoteDockWindowNativeImpl(nextId("dockwin"), session)

    override fun createToolPalette(): ToolPaletteNativeImpl<*> =
        RemoteToolPaletteNativeImpl(nextId("toolpal"), session)

    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        RemoteContainerNativeImpl(nextId("cnt"), classPrefix, "genericui:container", session)

    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> =
        RemoteContainerNativeImpl(nextId("cnt"), classPrefix, tagName, session)

    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        RemoteStyledContainerNativeImpl(nextId("scnt"), classPrefix, tagName, session)

    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        RemoteStyledComponentNativeImpl(nextId("scmp"), classPrefix, tagName, session)

    override fun createBookContainer(): BookContainerNativeImpl<*> =
        RemoteBookContainerNativeImpl(nextId("book"), session)

    override fun createScrollView(): ScrollViewNativeImpl<*> =
        RemoteComponentPeer(
            componentId = nextId("scroll"),
            kind = RemoteComponentKind.SCROLL_VIEW,
            componentClassPrefix = "overflow-auto",
            htmlTag = "div",
            session = session
        )

    override fun createScrollView(tagName: String): ScrollViewNativeImpl<*> =
        RemoteComponentPeer(
            componentId = nextId("scroll"),
            kind = RemoteComponentKind.SCROLL_VIEW,
            componentClassPrefix = "overflow-auto",
            htmlTag = tagName,
            session = session
        )

    override fun createDivider(): DividerNativeImpl<*> =
        RemoteComponentPeer(
            componentId = nextId("hr"),
            kind = RemoteComponentKind.DIVIDER,
            componentClassPrefix = "hr",
            htmlTag = "hr",
            session = session
        )

    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> =
        RemoteTextNativeImpl(nextId("txt"), tagName, classPrefix, session)

    override fun createMarkdownView(): MarkdownViewNativeImpl<*> =
        RemoteMarkdownViewNativeImpl(nextId("md"), session)

    override fun createImage(): ImageNativeImpl<*> =
        RemoteImageNativeImpl(nextId("img"), session)

    override fun createTable(): TableNativeImpl<*> =
        RemoteTableNativeImpl(nextId("tbl"), session)

    override fun createButton(classPrefix: String): ButtonNativeImpl<*> =
        RemoteComponentPeer(
            componentId = nextId("btn"),
            kind = RemoteComponentKind.BUTTON,
            componentClassPrefix = classPrefix,
            htmlTag = "button",
            session = session
        )

    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        RemoteStyledButtonNativeImpl(nextId("sbtn"), classPrefix, session)

    override fun createDropdown(): DropdownNativeImpl<*> =
        RemoteDropdownNativeImpl(nextId("drop"), session)

    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> =
        RemoteTextInputNativeImpl(nextId("input"), if (multiline) "form-control" else "form-control", multiline, session)

    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> =
        RemoteStyledTextInputNativeImpl(nextId("sinput"), classPrefix, multiline, session)

    override fun createSelect(editable: Boolean): SelectNativeImpl<*> =
        RemoteSelectNativeImpl(nextId("sel"), session, editable = editable)

    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> =
        RemoteComponentPeer(
            componentId = nextId("chk"),
            kind = RemoteComponentKind.CHECKBOX,
            componentClassPrefix = "",
            htmlTag = "input",
            session = session,
            initialProps = listOf(
                RemotePropEntry.ofBoolean("switchStyle", switchStyle),
                RemotePropEntry.ofBoolean("radioStyle", radioStyle)
            )
        )

    override fun createRangeSlider(): RangeSliderNativeImpl<*> =
        RemoteRangeSliderNativeImpl(nextId("rng"), session)

    override fun createTab(closable: Boolean): TabNativeImpl<*> =
        RemoteTabNativeImpl(nextId("tab"), closable, session)

    override fun createTabContainer(): TabContainerNativeImpl<*> =
        RemoteTabContainerNativeImpl(nextId("tabs"), session)

    override fun createNavbar(): NavbarNativeImpl<*> =
        RemoteNavbarNativeImpl(nextId("nav"), session)

    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> =
        RemoteBottomNavigationBarNativeImpl(nextId("bnav"), session)

    override fun createProgressBar(): ProgressBarNativeImpl<*> =
        RemoteProgressBarNativeImpl(nextId("prog"), session)

    override fun createSpinner(): SpinnerNativeImpl<*> =
        RemoteSpinnerNativeImpl(nextId("spin"), session)

    override fun createPopover(): PopoverNativeImpl<*> =
        RemotePopoverNativeImpl(nextId("pop"), session)

    override fun createDialogWindow(): DialogWindowNativeImpl<*> =
        RemoteDialogWindowNativeImpl(nextId("dlg"), session)

    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl =
        RemoteFileBrowserDialogNativeImpl(backendName)

    override fun createStandardDialogs(): StandardDialogsNativeImpl =
        RemoteStandardDialogsNativeImpl(backendName)

    override fun createLazyList(): LazyListNativeImpl<*> =
        RemoteLazyListNativeImpl(nextId("llist"), session)

    override fun createLazyGrid(): LazyGridNativeImpl<*> =
        RemoteLazyGridNativeImpl(nextId("lgrid"), session)

    override fun createTreeView(): TreeViewNativeImpl<*> =
        RemoteTreeViewNativeImpl(nextId("tree"), session)

    override fun createPermissionManager(): PermissionManagerNativeImpl =
        RemotePermissionManagerNativeImpl(backendName)

    override fun createSystemTray(): SystemTrayNativeImpl =
        RemoteSystemTrayNativeImpl(backendName)

    override fun createNetworkMonitor(): NetworkMonitorNativeImpl =
        RemoteNetworkMonitorNativeImpl(backendName)

    override fun createExtensionNativeImpl(component: AbstractComponent): NativeImpl<*>? =
        RemoteComponentRegistry.createServerNativeImpl(component, session)
}
