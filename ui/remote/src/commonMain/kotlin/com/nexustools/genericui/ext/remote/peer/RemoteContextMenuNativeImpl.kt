package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl

/**
 * Server-side [ContextMenuNativeImpl].
 */
class RemoteContextMenuNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.CONTEXT_MENU,
    componentClassPrefix = "dropdown-menu",
    htmlTag = "genericui:contextmenu",
    session = session
), ContextMenuNativeImpl<String> {

    override fun showAt(anchor: NativeImpl<*>?, x: Int, y: Int) {
        val anchorId = anchor?.let { resolveRemoteId(it) }
        emitProps(
            RemotePropEntry.ofString("anchorId", anchorId),
            RemotePropEntry.ofInt("popupX", x),
            RemotePropEntry.ofInt("popupY", y),
            RemotePropEntry.ofBoolean("popupVisible", true)
        )
    }

    override fun hide() {
        emitProps(RemotePropEntry.ofBoolean("popupVisible", false))
    }
}
