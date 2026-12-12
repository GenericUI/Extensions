package com.nexustools.genericui.ext.canvas3d.remote

import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GpuRenderContext
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.remote.peer.RemoteBaseNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.media.Canvas3DNativeImpl

/**
 * Server-side [Canvas3DNativeImpl] streaming GPU GL commands over binary extension frames
 * to the client's real [com.nexustools.genericui.component.media.Canvas3D].
 */
class RemoteCanvas3DNativeImpl(
    componentId: String,
    override val config: Canvas3DConfig,
    private val initialWidth: Int,
    private val initialHeight: Int,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.EXTENSION,
    componentClassPrefix = "canvas3d",
    htmlTag = "canvas",
    session = session,
    initialProps = listOf(
        RemotePropEntry.ofInt("width", initialWidth.coerceAtLeast(1)),
        RemotePropEntry.ofInt("height", initialHeight.coerceAtLeast(1)),
        RemotePropEntry.ofString("backend", GpuBackendType.OPENGL_ES.name)
    ),
    extensionKey = Canvas3DRemoteExtension.EXTENSION_KEY
), Canvas3DNativeImpl<String> {

    private val remoteGl = RemoteGLContext(componentId, session)
    override val activeBackend: GpuBackendType = GpuBackendType.OPENGL_ES
    override val activeAcceleration: GpuAcceleration = GpuAcceleration.HARDWARE
    override val vkContext: VKContext? = null
    override val glContext: GLContext = remoteGl

    private var onSurfaceCreatedListener: ((GpuRenderContext, Int, Int) -> Unit)? = null
    private var onSurfaceResizedListener: ((GpuRenderContext, Int, Int) -> Unit)? = null
    private var onBeforeFramePresentListener: ((Long, Double) -> Unit)? = null
    private var vblankCallback: ((Double?) -> Unit)? = null

    override fun getRenderingContext(): GpuRenderContext = remoteGl

    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (explicitTimestampMs: Double?) -> Unit) {
        vblankCallback = if (active) onVBlankFrame else null
    }

    override fun requestSingleRender() {
        remoteGl.flushBatch()
    }

    override fun setPointerEventsPassThrough(passThrough: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("pointerEventsPassThrough", passThrough))
    }

    override fun getSurfaceWidth(): Int = initialWidth
    override fun getSurfaceHeight(): Int = initialHeight
    override fun getDevicePixelRatio(): Float = session.clientCapabilities.displayDensityScale
    override fun captureFrameToRgba(): ByteArray {
        throw UnsupportedBackendCapabilityException("canvas3d.captureFrame", "Remote")
    }

    override fun captureFrameToJpeg(quality: Int): ByteArray {
        throw UnsupportedBackendCapabilityException("canvas3d.captureFrame", "Remote")
    }

    override fun setOnSurfaceCreated(listener: ((GpuRenderContext, Int, Int) -> Unit)?) {
        onSurfaceCreatedListener = listener
        listener?.invoke(remoteGl, initialWidth, initialHeight)
    }

    override fun setOnSurfaceResized(listener: ((GpuRenderContext, Int, Int) -> Unit)?) {
        onSurfaceResizedListener = listener
    }

    override fun setOnBeforeFramePresentListener(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }
}
