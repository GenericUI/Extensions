package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl

/**
 * Server-side [DockAreaNativeImpl].
 */
class RemoteDockAreaNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DOCK_AREA,
    componentClassPrefix = "",
    htmlTag = "genericui:dockarea",
    session = session
), DockAreaNativeImpl<String> {

    private var collapsedState: Boolean = false

    override fun setPosition(position: DockPosition) {
        emitProps(RemotePropEntry.ofString("position", position.name))
    }

    override fun setCollapsed(collapsed: Boolean) {
        collapsedState = collapsed
        emitProps(RemotePropEntry.ofBoolean("collapsed", collapsed))
    }

    override fun isCollapsed(): Boolean = collapsedState
}
