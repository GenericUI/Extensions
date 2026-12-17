package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl

/**
 * Server-side [MarkdownViewNativeImpl].
 */
internal class RemoteMarkdownViewNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.MARKDOWN_VIEW,
    componentClassPrefix = "",
    htmlTag = "genericui:markdownview",
    session = session
), MarkdownViewNativeImpl<String> {

    private var markdownState: String = ""

    override fun setMarkdown(markdown: String) {
        markdownState = markdown
        emitStringProp("markdown", markdown)
    }

    override fun getMarkdown(): String = markdownState
}
