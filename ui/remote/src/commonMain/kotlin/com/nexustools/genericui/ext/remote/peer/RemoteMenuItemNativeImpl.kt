package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl

/**
 * Server-side [MenuItemNativeImpl] syncing label, icon, shortcut, and checked state.
 */
class RemoteMenuItemNativeImpl(
    componentId: String,
    checkable: Boolean,
    radio: Boolean,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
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

    private var labelState: String = ""
    private var iconState: String? = null
    private var shortcutState: KeyShortcut? = null
    private var checkedState: Boolean = false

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

    override fun setShortcut(shortcut: KeyShortcut?) {
        shortcutState = shortcut
        emitProps(RemotePropEntry.ofString("shortcutText", shortcut?.toString()))
    }

    override fun getShortcut(): KeyShortcut? = shortcutState

    override fun setChecked(checked: Boolean) {
        checkedState = checked
        emitProps(RemotePropEntry.ofBoolean("checked", checked))
    }

    override fun isChecked(): Boolean = checkedState
}
