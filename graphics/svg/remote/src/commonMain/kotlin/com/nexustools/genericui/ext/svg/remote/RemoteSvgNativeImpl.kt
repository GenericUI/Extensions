package com.nexustools.genericui.ext.svg.remote

import com.nexustools.genericui.ext.remote.peer.RemoteBaseNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgNativeImpl
import com.nexustools.genericui.ext.svg.SvgXmlSerializer

/**
 * Server-side [SvgNativeImpl] serializing the mutable vector [Svg] scene graph as clean XML
 * markup over extension frames so the client renders crisp native vector graphics.
 */
class RemoteSvgNativeImpl(
    componentId: String,
    private val svgComponent: Svg,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.EXTENSION,
    componentClassPrefix = "svg",
    htmlTag = "svg",
    session = session,
    initialProps = listOf(
        RemotePropEntry.ofString("initialSvgXml", SvgXmlSerializer.serialize(svgComponent))
    ),
    extensionKey = SvgRemoteExtension.EXTENSION_KEY
), SvgNativeImpl<String> {

    private var lastSyncedMarkup: String = SvgXmlSerializer.serialize(svgComponent)

    override fun syncSvgScene(svg: Svg) {
        val xml = SvgXmlSerializer.serialize(svg)
        lastSyncedMarkup = xml
        session.emitExtensionCommand(
            extensionKey = SvgRemoteExtension.EXTENSION_KEY,
            componentId = componentId,
            payload = SvgRemoteCommandCodec.encodeSyncXml(xml)
        )
    }

    override fun invalidateSvgScene() {
        syncSvgScene(svgComponent)
    }
}
