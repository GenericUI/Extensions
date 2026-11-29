package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl

/**
 * Server-side [DropdownNativeImpl].
 */
class RemoteDropdownNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DROPDOWN,
    componentClassPrefix = "",
    htmlTag = "genericui:dropdownbutton",
    session = session
), DropdownNativeImpl<String> {

    private var onItemSelectedListener: ((String) -> Unit)? = null
    private var onPrimaryActionListener: (() -> Unit)? = null

    override fun setLabel(label: String) {
        emitProps(RemotePropEntry.ofString("label", label))
    }

    override fun setItems(items: List<Pair<String, String>>) {
        emitProps(RemotePropEntry.ofStringPairs("items", items))
    }

    override fun setOnItemSelected(listener: ((String) -> Unit)?) {
        onItemSelectedListener = listener
    }

    override fun setOnPrimaryAction(listener: (() -> Unit)?) {
        onPrimaryActionListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.DROPDOWN_ITEM_SELECTED -> event.stringValue?.let { onItemSelectedListener?.invoke(it) }
            else -> super.handleSpecificEvent(event)
        }
    }
}
