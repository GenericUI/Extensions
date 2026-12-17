package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl

/**
 * Server-side [MenuNativeImpl].
 */
internal class RemoteMenuNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.MENU,
    componentClassPrefix = "nav-item",
    htmlTag = "genericui:menu",
    session = session
), MenuNativeImpl<String> {
    override fun setIcon(icon: String?) = super<RemoteComponentPeer>.setIcon(icon)

    override fun getIcon(): String? = super<RemoteComponentPeer>.getIcon()
}
