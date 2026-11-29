package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl

/**
 * Server-side [BottomNavigationBarNativeImpl].
 */
class RemoteBottomNavigationBarNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.BOTTOM_NAVIGATION_BAR,
    componentClassPrefix = "",
    htmlTag = "genericui:bottomnavigationbar",
    session = session
), BottomNavigationBarNativeImpl<String> {

    private var selectedItemIdState: String? = null
    private var onItemSelectedListener: ((String) -> Unit)? = null

    override fun setItems(items: List<Triple<String, String, String?>>) {
        emitProps(RemotePropEntry.ofStringTriples("items", items))
    }

    override fun setSelectedItemId(itemId: String) {
        selectedItemIdState = itemId
        emitProps(RemotePropEntry.ofString("selectedItemId", itemId))
    }

    override fun getSelectedItemId(): String? = selectedItemIdState

    override fun setOnItemSelected(listener: ((String) -> Unit)?) {
        onItemSelectedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.BOTTOM_NAV_ITEM_SELECTED) {
            val id = event.stringValue
            if (id != null) {
                selectedItemIdState = id
                onItemSelectedListener?.invoke(id)
            }
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
