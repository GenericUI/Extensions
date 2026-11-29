package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl

/**
 * Server-side [PopoverNativeImpl].
 */
class RemotePopoverNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.POPOVER,
    componentClassPrefix = "",
    htmlTag = "genericui:popover",
    session = session
), PopoverNativeImpl<String> {

    override fun setTitle(title: String?) {
        emitProps(RemotePropEntry.ofString("title", title))
    }

    override fun setPlacement(placement: Placement) {
        emitProps(RemotePropEntry.ofString("placement", placement.name))
    }

    override fun showAnchored(anchor: NativeImpl<*>?, x: Int, y: Int) {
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
