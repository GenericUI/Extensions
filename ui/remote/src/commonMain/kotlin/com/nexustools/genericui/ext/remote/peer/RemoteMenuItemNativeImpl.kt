package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl

/**
 * Server-side [MenuItemNativeImpl] syncing label, icon, shortcut, and checked state.
 */
internal class RemoteMenuItemNativeImpl(
    componentId: String,
    checkable: Boolean,
    radio: Boolean,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.MENU_ITEM,
    componentClassPrefix = "dropdown-item",
    htmlTag = "genericui:menuitem",
    session = session,
    initialProps = listOf(
        RemotePropEntry.ofBoolean("checkable", checkable),
        RemotePropEntry.ofBoolean("radio", radio)
    )
), MenuItemNativeImpl<String> {

    private var shortcutState: KeyShortcut? = null

    override fun setShortcut(shortcut: KeyShortcut?) {
        shortcutState = shortcut
        emitStringProp("shortcutText", shortcut?.toString())
    }

    override fun getShortcut(): KeyShortcut? = shortcutState

    override fun getIcon(): String? = super<RemoteComponentPeer>.getIcon()
}
