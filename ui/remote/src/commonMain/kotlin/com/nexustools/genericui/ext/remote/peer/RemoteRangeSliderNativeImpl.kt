package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.form.RangeSliderNativeImpl

/**
 * Server-side [RangeSliderNativeImpl].
 */
class RemoteRangeSliderNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.RANGE_SLIDER,
    componentClassPrefix = "",
    htmlTag = "input",
    session = session
), RangeSliderNativeImpl<String> {

    private var valueState: Double = 0.0
    private var onValueChangedListener: ((Double) -> Unit)? = null

    override fun setRange(min: Double, max: Double, step: Double) {
        emitProps(
            RemotePropEntry.ofDouble("min", min),
            RemotePropEntry.ofDouble("max", max),
            RemotePropEntry.ofDouble("step", step)
        )
    }

    override fun setValue(value: Double) {
        valueState = value
        emitProps(RemotePropEntry.ofDouble("value", value))
    }

    override fun getValue(): Double = valueState

    override fun setOnValueChanged(listener: ((Double) -> Unit)?) {
        onValueChangedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.SLIDER_VALUE_CHANGED) {
            valueState = event.doubleValue
            onValueChangedListener?.invoke(event.doubleValue)
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
