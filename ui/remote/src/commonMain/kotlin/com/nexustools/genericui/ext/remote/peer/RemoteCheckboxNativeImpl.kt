package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl

/**
 * Server-side [CheckboxNativeImpl] supporting standard checkbox, switch, and radio modes.
 */
class RemoteCheckboxNativeImpl(
    componentId: String,
    switchStyle: Boolean,
    radioStyle: Boolean,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.CHECKBOX,
    componentClassPrefix = "",
    htmlTag = "input",
    session = session,
    initialProps = listOf(
        RemotePropEntry.ofBoolean("switchStyle", switchStyle),
        RemotePropEntry.ofBoolean("radioStyle", radioStyle)
    )
), CheckboxNativeImpl<String> {

    private var labelState: String = ""
    private var checkedState: Boolean = false
    private var onCheckedChangedListener: ((Boolean) -> Unit)? = null

    override fun setLabel(label: String) {
        labelState = label
        emitProps(RemotePropEntry.ofString("label", label))
    }

    override fun getLabel(): String = labelState

    override fun setChecked(checked: Boolean) {
        checkedState = checked
        emitProps(RemotePropEntry.ofBoolean("checked", checked))
    }

    override fun isChecked(): Boolean = checkedState

    override fun setOnCheckedChanged(listener: ((Boolean) -> Unit)?) {
        onCheckedChangedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.CHECKED_CHANGED) {
            checkedState = event.boolValue
            onCheckedChangedListener?.invoke(event.boolValue)
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
