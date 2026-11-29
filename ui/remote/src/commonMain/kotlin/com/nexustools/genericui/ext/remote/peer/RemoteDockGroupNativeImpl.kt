package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.dock.DockGroupNativeImpl

/**
 * Server-side [DockGroupNativeImpl].
 */
class RemoteDockGroupNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DOCK_GROUP,
    componentClassPrefix = "",
    htmlTag = "genericui:dockgroup",
    session = session
), DockGroupNativeImpl<String> {

    private var groupModeState: DockGroupMode = DockGroupMode.TABS
    private var activePanelIndexState: Int = 0

    override fun setGroupMode(mode: DockGroupMode) {
        groupModeState = mode
        emitProps(RemotePropEntry.ofString("groupMode", mode.name))
    }

    override fun getGroupMode(): DockGroupMode = groupModeState

    override fun setActivePanelIndex(index: Int) {
        activePanelIndexState = index
        emitProps(RemotePropEntry.ofInt("activePanelIndex", index))
    }

    override fun getActivePanelIndex(): Int = activePanelIndexState
}
