package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.feedback.SpinnerNativeImpl

/**
 * Server-side [SpinnerNativeImpl].
 */
internal class RemoteSpinnerNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.SPINNER,
    componentClassPrefix = "",
    htmlTag = "genericui:spinner",
    session = session
), SpinnerNativeImpl<String> {

    override fun setGrowStyle(grow: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("growStyle", grow))
    }

    override fun setLabel(label: String?) {
        emitProps(RemotePropEntry.ofString("label", label))
    }
}
