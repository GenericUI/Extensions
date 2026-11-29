package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl

/**
 * Server-side [MenuBarNativeImpl] whose [Menu] / [MenuItem] tree renders natively on the client.
 */
class RemoteMenuBarNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.MENU_BAR,
    componentClassPrefix = "navbar-nav",
    htmlTag = "genericui:menubar",
    session = session
), MenuBarNativeImpl<String>
