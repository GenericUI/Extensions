package com.nexustools.genericui.ext.canvas3d.remote

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.threading.GenericUiThreading
import kotlin.math.roundToInt

/**
 * [RemoteComponentProxyHandler] replicating [Canvas3D] GL shader and draw commands over binary frames.
 */
class Canvas3DRemoteProxyHandler : RemoteComponentProxyHandler {
    private val handleTables = linkedMapOf<String, Canvas3DRemoteCommandEncoder.ClientGlHandleTable>()

    override val extensionKey: String
        get() = Canvas3DRemoteExtension.EXTENSION_KEY

    override fun supportsServerComponent(component: AbstractComponent): Boolean =
        component is Canvas3D

    override fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>? {
        if (component !is Canvas3D) return null
        val w = component.style.width?.resolvePx()?.roundToInt() ?: 800
        val h = component.style.height?.resolvePx()?.roundToInt() ?: 600
        return RemoteCanvas3DNativeImpl(
            componentId = session.allocateComponentId("c3d"),
            config = component.config,
            initialWidth = w.coerceAtLeast(1),
            initialHeight = h.coerceAtLeast(1),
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
        handleTables[componentId] = Canvas3DRemoteCommandEncoder.ClientGlHandleTable()
        return Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = w,
            height = h
        )
    }

    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        val canvas3d = component as? Canvas3D ?: return
        val gl = canvas3d.glContext ?: (canvas3d.resolveRenderingContext() as? GLContext) ?: return
        val table = handleTables.getOrPut(componentId) { Canvas3DRemoteCommandEncoder.ClientGlHandleTable() }
        Canvas3DRemoteCommandEncoder.replayBatch(payload, gl, table) {
            GenericUiThreading.runOnUi {
                canvas3d.nativeImpl?.let {
                    (it as? com.nexustools.genericui.nativeimpl.media.Canvas3DNativeImpl<*>)?.requestSingleRender()
                }
            }
        }
    }
}
