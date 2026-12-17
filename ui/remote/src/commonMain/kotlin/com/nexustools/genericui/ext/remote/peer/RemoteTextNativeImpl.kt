package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl

/**
 * Server-side [TextNativeImpl].
 */
internal class RemoteTextNativeImpl(
    componentId: String,
    tagName: String,
    classPrefix: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.TEXT,
    componentClassPrefix = classPrefix,
    htmlTag = tagName,
    session = session
), TextNativeImpl<String> {

    private var maxLinesState: Int? = null

    override fun setMaxLines(maxLines: Int?) {
        maxLinesState = maxLines
        emitNullableIntProp("maxLines", maxLines)
    }

    override fun getMaxLines(): Int? = maxLinesState
}
