package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl

/**
 * Server-side [MenuNativeImpl].
 */
class RemoteMenuNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.MENU,
    componentClassPrefix = "nav-item",
    htmlTag = "genericui:menu",
    session = session
), MenuNativeImpl<String> {

    private var labelState: String = ""
    private var iconState: String? = null

    override fun setLabel(label: String) {
        labelState = label
        emitProps(RemotePropEntry.ofString("label", label))
    }

    override fun getLabel(): String = labelState

    override fun setIcon(icon: String?) {
        iconState = icon
        emitProps(RemotePropEntry.ofString("icon", icon))
    }

    override fun getIcon(): String? = iconState
}
