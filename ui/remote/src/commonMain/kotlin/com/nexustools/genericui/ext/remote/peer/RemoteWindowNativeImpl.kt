package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTitleBarSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteWindowChromeMessage
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.geometry.Point
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration

/**
 * Server-side [WindowNativeImpl] whose titlebar/menu/navbar capabilities mirror the connected
 * client's negotiated [TitleCapabilities] and stream live window chrome updates over the wire.
 */
internal class RemoteWindowNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.WINDOW,
    componentClassPrefix = "window",
    htmlTag = "genericui:window",
    session = session
), WindowNativeImpl<String> {

    private var titleState: String = "GenericUI Remote"
    private var windowIconState: String? = null
    private var sizeState: Size = Size(
        width = session.clientCapabilities.viewportWidth.coerceAtLeast(320),
        height = session.clientCapabilities.viewportHeight.coerceAtLeast(240)
    )
    private var positionState: Point = Point.ZERO
    private var explicitPosition: Boolean = false
    private var minSizeState: Size? = null
    private var alwaysOnTopState: Boolean = false
    private var aspectRatioState: Double? = null
    private var windowStateValue: WindowState = WindowState.NORMAL
    private var fullscreenState: Boolean = false
    private var cutoutModeState: DisplayCutoutMode = DisplayCutoutMode.DEFAULT
    private var undecoratedState: Boolean = false
    private var fullscreenElementImpl: NativeImpl<*>? = null

    private var currentTitleBar: TitleBar? = null
    private var currentMenuBarId: String? = null
    private var currentNavBarId: String? = null
    private var currentBottomNavBarId: String? = null

    private var onResizeListener: ((WindowConfiguration) -> Unit)? = null
    private var onStateChangedListener: ((WindowState) -> Unit)? = null
    private var onMovedListener: ((Int, Int) -> Unit)? = null
    private var onFocusChangedListener: ((Boolean) -> Unit)? = null
    private var onCloseRequestedListener: (() -> Boolean)? = null

    private val negotiatedCaps: TitleCapabilities
        get() = session.clientCapabilities.titleCapabilities

    override val supportsCustomTitleBar: Boolean
        get() = negotiatedCaps.supportsCustomTitleBar

    override val supportsEmbeddedMenuBarInTitleBar: Boolean
        get() = negotiatedCaps.supportsEmbeddedMenuBar

    override val supportsMultiWindow: Boolean
        get() = true

    override val supportsNavbarMenuBar: Boolean
        get() = negotiatedCaps.menuBarRendersAsNavbar || negotiatedCaps.titleBarRendersAsNavbar

    override val supportsMobileNavbarMenuBar: Boolean
        get() = supportsNavbarMenuBar

    override fun getTitleCapabilities(): TitleCapabilities = negotiatedCaps

    override fun onChildAttached(childId: String, index: Int) {
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.ATTACH_ROOT,
                parentId = componentId,
                childId = childId,
                index = index
            )
        )
    }

    private fun componentIdOf(comp: com.nexustools.genericui.core.AbstractComponent): String? {
        val impl = comp.nativeImpl ?: return null
        return resolveRemoteId(impl)
    }

    private fun buildTitleBarSnapshot(tb: TitleBar?): RemoteTitleBarSnapshot? {
        tb ?: return null
        return RemoteTitleBarSnapshot(
            embedMenuBar = tb.embedMenuBar,
            showWindowTitle = tb.showWindowTitle,
            showWindowIcon = tb.showWindowIcon,
            heightPx = tb.heightPx,
            controlsPlacement = tb.controlsPlacement,
            customTitleBar = tb.customTitleBar,
            showMinimizeButton = tb.showMinimizeButton,
            showMaximizeButton = tb.showMaximizeButton,
            showCloseButton = tb.showCloseButton,
            iconPath = tb.iconPath,
            leadingComponentIds = tb.leadingComponents.mapNotNull { componentIdOf(it) },
            centerComponentIds = tb.centerComponents.mapNotNull { componentIdOf(it) },
            trailingComponentIds = tb.trailingComponents.mapNotNull { componentIdOf(it) }
        )
    }

    fun emitChromeSync() {
        session.send(
            RemoteWindowChromeMessage(
                windowId = componentId,
                title = titleState,
                windowIcon = windowIconState,
                fullscreen = fullscreenState,
                cutoutMode = cutoutModeState,
                undecorated = undecoratedState,
                alwaysOnTop = alwaysOnTopState,
                titleBar = buildTitleBarSnapshot(currentTitleBar),
                menuBarComponentId = currentMenuBarId,
                navBarComponentId = currentNavBarId,
                bottomNavigationBarComponentId = currentBottomNavBarId
            )
        )
    }

    override fun setTitle(title: String) {
        titleState = title
        emitChromeSync()
    }

    override fun getTitle(): String = titleState

    override fun setWindowIcon(iconPathOrSvg: String?) {
        windowIconState = iconPathOrSvg
        emitChromeSync()
    }

    override fun setWindowSize(size: Size) {
        sizeState = size
        emitProps(
            RemotePropEntry.ofInt("windowWidth", size.width),
            RemotePropEntry.ofInt("windowHeight", size.height)
        )
    }

    override fun getWindowSize(): Size = sizeState

    override fun setWindowPosition(x: Int, y: Int) {
        positionState = Point(x.toFloat(), y.toFloat())
        explicitPosition = true
    }

    override fun getWindowPosition(): Point = positionState
    override fun hasExplicitWindowPosition(): Boolean = explicitPosition

    override fun getMinWindowSize(): Size? = minSizeState
    override fun setMinWindowSize(minSize: Size?) {
        minSizeState = minSize
    }

    override fun setAlwaysOnTop(alwaysOnTop: Boolean) {
        alwaysOnTopState = alwaysOnTop
        emitChromeSync()
    }

    override fun isAlwaysOnTop(): Boolean = alwaysOnTopState

    override fun setAspectRatio(aspectRatio: Double?) {
        aspectRatioState = aspectRatio
    }

    override fun getAspectRatio(): Double? = aspectRatioState

    override fun setWindowState(state: WindowState) {
        windowStateValue = state
        emitProps(RemotePropEntry.ofString("windowState", state.name))
    }

    override fun getWindowState(): WindowState = windowStateValue

    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) {
        fullscreenState = fullscreen
        cutoutModeState = cutoutMode
        emitChromeSync()
    }

    override fun isFullscreen(): Boolean = fullscreenState

    override fun setFullscreenElement(elementImpl: NativeImpl<*>?, cutoutMode: DisplayCutoutMode) {
        fullscreenElementImpl = elementImpl
        cutoutModeState = cutoutMode
        val targetId = elementImpl?.let { resolveRemoteId(it) }
        emitProps(
            RemotePropEntry.ofString("fullscreenElementId", targetId),
            RemotePropEntry.ofString("cutoutMode", cutoutMode.name)
        )
    }

    override fun getFullscreenElement(): NativeImpl<*>? = fullscreenElementImpl

    override fun applyTitleBarInstructions(titleBar: TitleBar?) {
        currentTitleBar = titleBar
        emitChromeSync()
    }

    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {
        currentMenuBarId = menuBarImpl?.let { resolveRemoteId(it) }
        emitChromeSync()
    }

    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {
        currentNavBarId = navBarImpl?.let { resolveRemoteId(it) }
        emitChromeSync()
    }

    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {
        currentBottomNavBarId = bottomNavImpl?.let { resolveRemoteId(it) }
        emitChromeSync()
    }

    override fun isUndecorated(): Boolean = undecoratedState

    override fun setUndecorated(undecorated: Boolean) {
        undecoratedState = undecorated
        emitChromeSync()
    }

    override fun showWindow() {
        emitProps(RemotePropEntry.ofBoolean("windowShown", true))
        emitChromeSync()
    }

    override fun closeWindow() {
        emitProps(RemotePropEntry.ofBoolean("windowClosed", true))
    }

    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {
        onResizeListener = listener
    }

    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {
        onStateChangedListener = listener
    }

    override fun setOnWindowMoved(listener: ((Int, Int) -> Unit)?) {
        onMovedListener = listener
    }

    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {
        onFocusChangedListener = listener
    }

    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {
        onCloseRequestedListener = listener
    }

    override fun configureAsToolModalWindow(
        ownerWindow: WindowNativeImpl<*>?,
        showInTaskbar: Boolean,
        minimizable: Boolean,
        alwaysOnTopOfOwner: Boolean
    ) {
        alwaysOnTopState = alwaysOnTopOfOwner
        emitChromeSync()
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.WINDOW_RESIZE -> {
                val w = event.width.coerceAtLeast(1)
                val h = event.height.coerceAtLeast(1)
                sizeState = Size(w, h)
                onResizeListener?.invoke(WindowConfiguration(widthPx = w, heightPx = h))
            }
            RemoteEventKind.WINDOW_STATE_CHANGED -> {
                val parsed = event.stringValue?.let { name ->
                    WindowState.entries.firstOrNull { it.name == name }
                } ?: WindowState.NORMAL
                windowStateValue = parsed
                onStateChangedListener?.invoke(parsed)
            }
            RemoteEventKind.WINDOW_FOCUS_CHANGED -> {
                onFocusChangedListener?.invoke(event.boolValue)
            }
            RemoteEventKind.WINDOW_CLOSE_REQUESTED -> {
                onCloseRequestedListener?.invoke()
            }
            else -> super.handleSpecificEvent(event)
        }
    }
}
