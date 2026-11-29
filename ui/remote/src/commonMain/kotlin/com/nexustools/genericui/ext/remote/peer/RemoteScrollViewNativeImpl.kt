package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl

/**
 * Server-side [ScrollViewNativeImpl] replicating scroll commands across the binary transport.
 */
class RemoteScrollViewNativeImpl(
    componentId: String,
    htmlTag: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.SCROLL_VIEW,
    componentClassPrefix = "overflow-auto",
    htmlTag = htmlTag,
    session = session
), ScrollViewNativeImpl<String> {

    override fun scrollToBottom() {
        emitProps(RemotePropEntry.ofBoolean("scrollToBottom", true))
    }
}
