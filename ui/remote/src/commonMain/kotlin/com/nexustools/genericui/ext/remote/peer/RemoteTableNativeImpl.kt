package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl

/**
 * Server-side [TableNativeImpl].
 */
class RemoteTableNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.TABLE,
    componentClassPrefix = "",
    htmlTag = "table",
    session = session
), TableNativeImpl<String> {

    override fun setHeaders(headers: List<String>) {
        emitProps(RemotePropEntry.ofStringList("headers", headers))
    }

    override fun setRows(rows: List<List<String>>) {
        emitProps(RemotePropEntry.ofStringMatrix("rows", rows))
    }

    override fun setStriped(striped: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("striped", striped))
    }

    override fun setHoverable(hoverable: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("hoverable", hoverable))
    }

    override fun setColumnWeights(weights: FloatArray) {
        emitProps(RemotePropEntry.ofFloatArray("columnWeights", weights))
    }
}
