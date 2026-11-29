package com.nexustools.genericui.ext.canvas2d.remote

import com.nexustools.genericui.ext.canvas2d.Canvas2DExtension
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.remote.peer.RemoteBaseNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl

/**
 * Server-side [Canvas2DNativeImpl] exporting 2D vector drawing commands cleanly over binary
 * extension frames to the client's real [com.nexustools.genericui.component.media.Canvas2D].
 */
class RemoteCanvas2DNativeImpl(
    componentId: String,
    initialWidth: Int,
    initialHeight: Int,
    doubleBuffer: Boolean,
    initialAntialias: Boolean,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.EXTENSION,
    componentClassPrefix = "canvas2d",
    htmlTag = "canvas",
    session = session,
    initialProps = listOf(
        RemotePropEntry.ofInt("width", initialWidth.coerceAtLeast(1)),
        RemotePropEntry.ofInt("height", initialHeight.coerceAtLeast(1)),
        RemotePropEntry.ofBoolean("doubleBuffer", doubleBuffer),
        RemotePropEntry.ofBoolean("antialias", initialAntialias)
    ),
    extensionKey = Canvas2DRemoteExtension.EXTENSION_KEY
), Canvas2DNativeImpl<String> {

    private val localBuffer: ImageBuffer = Canvas2DExtension.createImageBuffer(
        width = initialWidth.coerceAtLeast(1),
        height = initialHeight.coerceAtLeast(1),
        doubleBuffer = doubleBuffer,
        antialias = initialAntialias
    )
    private val remoteContext = RemoteCanvas2DContext(componentId, session, localBuffer.getContext())
    private var pointerPassThrough: Boolean = false
    private var vblankCallback: ((Double?) -> Unit)? = null
    private var surfaceResizedListener: ((Int, Int) -> Unit)? = null
    private var beforeFramePresentListener: ((Long, Double) -> Unit)? = null

    override fun getRenderingContext(): ImageBuffer2DContext = remoteContext

    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (explicitTimestampMs: Double?) -> Unit) {
        vblankCallback = if (active) onVBlankFrame else null
    }

    override fun requestSingleRender() {
        remoteContext.flushCommands()
    }

    override fun setPointerEventsPassThrough(passThrough: Boolean) {
        pointerPassThrough = passThrough
        emitProps(RemotePropEntry.ofBoolean("pointerEventsPassThrough", passThrough))
    }

    override fun getSurfaceWidth(): Int = localBuffer.width
    override fun getSurfaceHeight(): Int = localBuffer.height
    override fun getDevicePixelRatio(): Float = session.clientCapabilities.displayDensityScale

    override fun captureFrameToRgba(): ByteArray = localBuffer.directRgbaBytes()

    override fun captureFrameToJpeg(quality: Int): ByteArray =
        ImageLoader.encode(
            localBuffer.toImageBuffer(),
            ImageEncodeOptions(format = ImageFormat.JPEG, quality = quality)
        )

    override fun setOnSurfaceResizedListener(listener: ((Int, Int) -> Unit)?) {
        surfaceResizedListener = listener
    }

    override fun setOnBeforeFramePresentListener(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        beforeFramePresentListener = listener
    }
}
