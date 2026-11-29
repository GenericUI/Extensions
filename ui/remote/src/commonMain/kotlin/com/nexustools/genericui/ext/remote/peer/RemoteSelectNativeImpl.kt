package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.form.SelectNativeImpl

/**
 * Server-side [SelectNativeImpl].
 */
class RemoteSelectNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.SELECT,
    componentClassPrefix = "",
    htmlTag = "select",
    session = session
), SelectNativeImpl<String> {

    private var selectedValueState: String? = null
    private var onSelectionChangedListener: ((String) -> Unit)? = null

    override fun setOptions(options: List<Pair<String, String>>) {
        emitProps(RemotePropEntry.ofStringPairs("options", options))
    }

    override fun setSelectedValue(value: String?) {
        selectedValueState = value
        emitProps(RemotePropEntry.ofString("selectedValue", value))
    }

    override fun getSelectedValue(): String? = selectedValueState

    override fun setOnSelectionChanged(listener: ((String) -> Unit)?) {
        onSelectionChangedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.SELECTION_CHANGED) {
            val next = event.stringValue
            selectedValueState = next
            if (next != null) {
                onSelectionChangedListener?.invoke(next)
            }
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
