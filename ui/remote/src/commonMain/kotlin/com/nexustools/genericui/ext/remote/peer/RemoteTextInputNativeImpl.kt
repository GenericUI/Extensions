package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl

/**
 * Server-side [TextInputNativeImpl] handling bidirectional value sync and submit events.
 */
internal open class RemoteTextInputNativeImpl(
    componentId: String,
    classPrefix: String,
    multiline: Boolean,
    session: RemoteServerSessionBridge,
    kind: RemoteComponentKind = RemoteComponentKind.TEXT_INPUT
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = kind,
    componentClassPrefix = classPrefix,
    htmlTag = if (multiline) "textarea" else "input",
    session = session,
    initialProps = listOf(RemotePropEntry.ofBoolean("multiline", multiline))
), TextInputNativeImpl<String> {

    private var valueState: String = ""
    private var placeholderState: String = ""
    private var labelState: String? = null
    private var onValueChangedListener: ((String) -> Unit)? = null
    private var onSubmitListener: ((String) -> Unit)? = null

    override fun setValue(value: String) {
        valueState = value
        emitProps(RemotePropEntry.ofString("value", value))
    }

    override fun getValue(): String = valueState

    override fun setPlaceholder(placeholder: String) {
        placeholderState = placeholder
        emitProps(RemotePropEntry.ofString("placeholder", placeholder))
    }

    override fun getPlaceholder(): String = placeholderState

    override fun setLabel(label: String?) {
        labelState = label
        emitProps(RemotePropEntry.ofString("label", label))
    }

    override fun getLabel(): String? = labelState

    override fun setReadOnly(readOnly: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("readOnly", readOnly))
    }

    override fun setPasswordMode(password: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("passwordMode", password))
    }

    override fun setMultiline(multiline: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("multiline", multiline))
    }

    override fun setOnValueChanged(listener: ((String) -> Unit)?) {
        onValueChangedListener = listener
    }

    override fun setOnSubmit(listener: ((String) -> Unit)?) {
        onSubmitListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.VALUE_CHANGED -> {
                val next = event.stringValue ?: ""
                valueState = next
                onValueChangedListener?.invoke(next)
            }
            RemoteEventKind.SUBMIT -> {
                val next = event.stringValue ?: valueState
                valueState = next
                onSubmitListener?.invoke(next)
            }
            else -> super.handleSpecificEvent(event)
        }
    }
}
