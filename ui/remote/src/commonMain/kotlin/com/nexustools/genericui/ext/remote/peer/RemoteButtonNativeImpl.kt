package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl

/**
 * Server-side [ButtonNativeImpl] replicating button text and icon.
 */
open class RemoteButtonNativeImpl(
    componentId: String,
    classPrefix: String,
    session: RemoteServerSessionBridge,
    kind: RemoteComponentKind = RemoteComponentKind.BUTTON
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = kind,
    componentClassPrefix = classPrefix,
    htmlTag = "button",
    session = session
), ButtonNativeImpl<String> {

    private var textState: String = ""
    private var iconState: String? = null

    override fun setText(text: String) {
        textState = text
        emitProps(RemotePropEntry.ofString("text", text))
    }

    override fun getText(): String = textState

    override fun setIcon(icon: String?) {
        iconState = icon
        emitProps(RemotePropEntry.ofString("icon", icon))
    }

    override fun getIcon(): String? = iconState
}
