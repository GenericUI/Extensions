package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.nativeimpl.dock.DockWindowNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl

/**
 * Server-side [DockWindowNativeImpl].
 */
internal class RemoteDockWindowNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DOCK_WINDOW,
    componentClassPrefix = "",
    htmlTag = "genericui:dockwindow",
    session = session
), DockWindowNativeImpl<String> {

    override val isToolModalWindow: Boolean = true
    override val hasTaskbarEntry: Boolean = false
    override val isMinimizable: Boolean = false
    override val isAlwaysOnTopOfOwner: Boolean = true

    private var onCloseRequestedListener: (() -> Unit)? = null

    override fun setTitle(title: String) {
        emitProps(RemotePropEntry.ofString("title", title))
    }

    override fun setWindowBounds(bounds: Rect) {
        emitProps(
            RemotePropEntry.ofInt("x", bounds.x),
            RemotePropEntry.ofInt("y", bounds.y),
            RemotePropEntry.ofInt("width", bounds.width),
            RemotePropEntry.ofInt("height", bounds.height)
        )
    }

    override fun showDockWindow() {
        emitProps(RemotePropEntry.ofBoolean("shown", true))
    }

    override fun hideDockWindow() {
        emitProps(RemotePropEntry.ofBoolean("shown", false))
    }

    override fun setOnDockWindowCloseRequested(listener: (() -> Unit)?) {
        onCloseRequestedListener = listener
    }

    override fun attachToOwnerWindow(ownerWindow: WindowNativeImpl<*>?) {
        val ownerId = ownerWindow?.let { resolveRemoteId(it) }
        emitProps(RemotePropEntry.ofString("ownerWindowId", ownerId))
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.DOCK_WINDOW_CLOSE_REQUESTED) {
            onCloseRequestedListener?.invoke()
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
