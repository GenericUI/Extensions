package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl

/**
 * Server-side [TextNativeImpl].
 */
class RemoteTextNativeImpl(
    componentId: String,
    tagName: String,
    classPrefix: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.TEXT,
    componentClassPrefix = classPrefix,
    htmlTag = tagName,
    session = session
), TextNativeImpl<String> {

    private var textState: String = ""
    private var maxLinesState: Int? = null

    override fun setText(text: String) {
        textState = text
        emitProps(RemotePropEntry.ofString("text", text))
    }

    override fun getText(): String = textState

    override fun setMaxLines(maxLines: Int?) {
        maxLinesState = maxLines
        if (maxLines == null) {
            emitProps(RemotePropEntry.ofNull("maxLines"))
        } else {
            emitProps(RemotePropEntry.ofInt("maxLines", maxLines))
        }
    }

    override fun getMaxLines(): Int? = maxLinesState
}
