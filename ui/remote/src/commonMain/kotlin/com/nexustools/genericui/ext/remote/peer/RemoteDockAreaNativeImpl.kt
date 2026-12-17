package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl

/**
 * Server-side [DockAreaNativeImpl].
 */
internal class RemoteDockAreaNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.DOCK_AREA,
    componentClassPrefix = "",
    htmlTag = "genericui:dockarea",
    session = session
), DockAreaNativeImpl<String> {

    private var collapsedState: Boolean = false

    override fun setPosition(position: DockPosition) = emitStringProp("position", position.name)

    override fun setCollapsed(collapsed: Boolean) {
        collapsedState = collapsed
        emitBoolProp("collapsed", collapsed)
    }

    override fun isCollapsed(): Boolean = collapsedState
}
