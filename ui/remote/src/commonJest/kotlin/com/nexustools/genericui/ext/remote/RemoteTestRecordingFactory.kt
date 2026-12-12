@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.ext.remote.peer.RemoteBaseContainerNativeImpl
import com.nexustools.genericui.ext.remote.peer.RemoteNativeFactory
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.geometry.Point
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.genericui.enums.window.WindowState
import kotlin.concurrent.atomics.AtomicInt

private class SinkSessionBridge(
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot
) : RemoteServerSessionBridge {
    private val seq = AtomicInt(1)
    override val sessionId: String = "local-recording-session"

    override fun allocateComponentId(prefix: String): String = "${prefix}_${seq.fetchAndAdd(1)}"
    override fun send(message: RemoteMessage) {}
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}
    override fun unregisterEventListener(componentId: String) {}
    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {
    }
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
}

internal class RecordingWindowNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge,
    private val caps: TitleCapabilities
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.WINDOW,
    componentClassPrefix = "window",
    htmlTag = "genericui:window",
    session = session
), WindowNativeImpl<String> {

    var recordedTitle: String = ""
        private set
    var recordedTitleBar: TitleBar? = null
        private set
    var recordedMenuBar: MenuBarNativeImpl<*>? = null
        private set
    var recordedNavBar: NativeImpl<*>? = null
        private set
    var recordedBottomNavBar: NativeImpl<*>? = null
        private set
    var recordedFullscreen: Boolean = false
        private set
    var recordedSize: Size = Size(
        session.clientCapabilities.viewportWidth,
        session.clientCapabilities.viewportHeight
    )

    override val supportsCustomTitleBar: Boolean get() = caps.supportsCustomTitleBar
    override val supportsEmbeddedMenuBarInTitleBar: Boolean get() = caps.supportsEmbeddedMenuBar
    override val supportsMultiWindow: Boolean get() = true
    override val supportsNavbarMenuBar: Boolean get() = caps.menuBarRendersAsNavbar || caps.titleBarRendersAsNavbar
    override val supportsMobileNavbarMenuBar: Boolean get() = supportsNavbarMenuBar

    override fun getTitleCapabilities(): TitleCapabilities = caps
    override fun setTitle(title: String) { recordedTitle = title }
    override fun getTitle(): String = recordedTitle
    override fun setWindowSize(size: Size) { recordedSize = size }
    override fun getWindowSize(): Size = recordedSize
    override fun setWindowPosition(x: Int, y: Int) {}
    override fun getWindowPosition(): Point = Point.ZERO
    override fun setWindowState(state: WindowState) {}
    override fun getWindowState(): WindowState = WindowState.NORMAL
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { recordedFullscreen = fullscreen }
    override fun isFullscreen(): Boolean = recordedFullscreen
    override fun applyTitleBarInstructions(titleBar: TitleBar?) { recordedTitleBar = titleBar }
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) { recordedMenuBar = menuBarImpl }
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) { recordedNavBar = navBarImpl }
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) { recordedBottomNavBar = bottomNavImpl }
    override fun showWindow() {}
    override fun closeWindow() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
    override fun configureAsToolModalWindow(
        ownerWindow: WindowNativeImpl<*>?,
        showInTaskbar: Boolean,
        minimizable: Boolean,
        alwaysOnTopOfOwner: Boolean
    ) {
    }
}

/**
 * Lightweight multiplatform [NativeFactory] delegating UI widgets to [RemoteNativeFactory]
 * while recording all window-level chrome calls on [lastCreatedWindow] for test assertions.
 */
internal class RemoteTestRecordingFactory(
    val capabilities: RemoteClientCapabilitiesSnapshot
) : NativeFactory by RemoteNativeFactory(SinkSessionBridge(capabilities)) {

    private val sinkBridge = SinkSessionBridge(capabilities)
    var lastCreatedWindow: RecordingWindowNativeImpl? = null
        private set

    override val backendTarget: BackendTarget get() = capabilities.backendTarget
    override val defaultTitleCapabilities: TitleCapabilities get() = capabilities.titleCapabilities
    override val supportsSystemMenuBar: Boolean get() = capabilities.supportsSystemMenuBar
    override val supportsMultipleWindows: Boolean get() = capabilities.supportsMultipleWindows
    override val displayDensityScale: Float get() = capabilities.displayDensityScale

    override fun createWindow(): WindowNativeImpl<*> =
        RecordingWindowNativeImpl(
            componentId = sinkBridge.allocateComponentId("localwin"),
            session = sinkBridge,
            caps = capabilities.titleCapabilities
        ).also { lastCreatedWindow = it }
}
