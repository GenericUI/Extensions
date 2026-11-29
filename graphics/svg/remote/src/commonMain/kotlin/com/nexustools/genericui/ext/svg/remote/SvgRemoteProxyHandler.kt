package com.nexustools.genericui.ext.svg.remote

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgNativeImpl

/**
 * [RemoteComponentProxyHandler] replicating vector [Svg] scenes cleanly from server to client.
 */
class SvgRemoteProxyHandler : RemoteComponentProxyHandler {
    override val extensionKey: String
        get() = SvgRemoteExtension.EXTENSION_KEY

    override fun supportsServerComponent(component: AbstractComponent): Boolean =
        component is Svg

    override fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>? {
        if (component !is Svg) return null
        return RemoteSvgNativeImpl(
            componentId = session.allocateComponentId("svg"),
            svgComponent = component,
            session = session
        )
    }

    override fun createClientComponent(
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent {
        val svg = Svg()
        val initialXml = initProps.firstOrNull { it.key == "initialSvgXml" }?.stringValue
        if (!initialXml.isNullOrBlank()) {
            svg.loadXml(initialXml)
        }
        return svg
    }

    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        val svg = component as? Svg ?: return
        SvgRemoteCommandCodec.decodeAndApply(
            payload = payload,
            onSyncXml = { xml -> svg.loadXml(xml) },
            onInvalidate = { (svg.nativeImpl as? SvgNativeImpl<*>)?.invalidateSvgScene() }
        )
    }
}
