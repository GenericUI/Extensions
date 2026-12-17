package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl

/**
 * Server-side [DockWorkspaceNativeImpl].
 */
internal class RemoteDockWorkspaceNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DOCK_WORKSPACE,
    componentClassPrefix = "",
    htmlTag = "genericui:dockworkspace",
    session = session
), DockWorkspaceNativeImpl<String> {

    override fun setCentralDocumentNative(centralImpl: NativeImpl<*>?) {
        val childId = centralImpl?.let { resolveRemoteId(it) }
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.SET_CENTRAL_DOCUMENT,
                parentId = componentId,
                childId = childId
            )
        )
    }

    override fun attachDockAreaNative(position: DockPosition, areaImpl: DockAreaNativeImpl<*>) {
        val areaId = resolveRemoteId(areaImpl)
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.ATTACH_DOCK_AREA,
                parentId = componentId,
                childId = areaId,
                extraId = position.name
            )
        )
    }

    override fun setWindowModeNative(modeName: String) {
        emitProps(RemotePropEntry.ofString("windowMode", modeName))
    }
}
