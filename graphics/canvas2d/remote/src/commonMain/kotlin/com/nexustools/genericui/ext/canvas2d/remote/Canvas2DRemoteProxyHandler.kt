package com.nexustools.genericui.ext.canvas2d.remote

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import kotlin.math.roundToInt

/**
 * [RemoteComponentProxyHandler] bridging server [Canvas2D] components to real client [Canvas2D]
 * components via binary vector draw commands.
 */
class Canvas2DRemoteProxyHandler : RemoteComponentProxyHandler {
    override val extensionKey: String
        get() = Canvas2DRemoteExtension.EXTENSION_KEY

    override fun supportsServerComponent(component: AbstractComponent): Boolean =
        component is Canvas2D

    override fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>? {
        if (component !is Canvas2D) return null
        val w = component.style.width?.resolvePx()?.roundToInt() ?: 800
        val h = component.style.height?.resolvePx()?.roundToInt() ?: 600
        return RemoteCanvas2DNativeImpl(
            componentId = session.allocateComponentId("c2d"),
            initialWidth = w.coerceAtLeast(1),
            initialHeight = h.coerceAtLeast(1),
            doubleBuffer = component.doubleBuffer,
            initialAntialias = component.antialias,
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
        val props = initProps.associateBy { it.key }
        val w = (props["width"]?.intValue ?: 800).coerceAtLeast(1)
        val h = (props["height"]?.intValue ?: 600).coerceAtLeast(1)
        val dbl = props["doubleBuffer"]?.boolValue ?: true
        val aa = props["antialias"]?.boolValue ?: true
        return Canvas2D(width = w, height = h, doubleBuffer = dbl, initialAntialias = aa)
    }

    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        val canvas = component as? Canvas2D ?: return
        Canvas2DRemoteCommandEncoder.replayBatch(payload, canvas.getContext())
    }
}
