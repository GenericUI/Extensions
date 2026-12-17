package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl

/**
 * Server-side [BookContainerNativeImpl].
 */
internal class RemoteBookContainerNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.BOOK_CONTAINER,
    componentClassPrefix = "book-container",
    htmlTag = "iframe",
    session = session
), BookContainerNativeImpl<String> {

    override fun setPageSize(pageSize: PrintPageSize, orientation: PrintPageOrientation, marginMm: Float) {
        emitProps(
            RemotePropEntry.ofString("pageSize", pageSize.name),
            RemotePropEntry.ofString("pageOrientation", orientation.name),
            RemotePropEntry.ofFloat("pageMarginMm", marginMm)
        )
    }

    override fun setDocumentTitle(title: String) = emitStringProp("documentTitle", title)

    override fun printBook(
        documentTitle: String,
        pageSize: PrintPageSize,
        orientation: PrintPageOrientation,
        marginMm: Float
    ): Boolean {
        emitProps(
            RemotePropEntry.ofString("printBookTitle", documentTitle),
            RemotePropEntry.ofString("pageSize", pageSize.name),
            RemotePropEntry.ofString("pageOrientation", orientation.name),
            RemotePropEntry.ofFloat("pageMarginMm", marginMm)
        )
        return true
    }
}
