package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import kotlinx.coroutines.CancellationException

/**
 * Server-side [ImageNativeImpl] replicating URL/placeholder/fit/tint properties and PNG-encoded
 * [ImageBuffer] frames to the client.
 */
internal class RemoteImageNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.IMAGE,
    componentClassPrefix = "",
    htmlTag = "img",
    session = session
), ImageNativeImpl<String> {

    private var sourceUrlState: String? = null
    private var imageBufferState: ImageBuffer? = null
    private var placeholderUrlState: String? = null
    private var fallbackTextState: String? = null
    private var objectFitState: ObjectFit = ObjectFit.CONTAIN
    private var antialiasingState: Boolean = true
    private var tintColorState: RgbaColor? = null
    private var tintModeState: ImageTintMode = ImageTintMode.NONE

    override fun setSourceUrl(url: String?) {
        sourceUrlState = url
        emitProps(RemotePropEntry.ofString("sourceUrl", url))
    }

    override fun getSourceUrl(): String? = sourceUrlState

    override fun setImageBuffer(buffer: ImageBuffer?) {
        if (buffer == null) {
            imageBufferState = null
            emitProps(RemotePropEntry.ofNull("imageBufferPng"))
            return
        }
        val requiredBytes = buffer.width.toLong() * buffer.height.toLong() * buffer.pixelFormat.bytesPerPixel.toLong()
        if (buffer.width <= 0 || buffer.height <= 0 || buffer.bytes.size < requiredBytes) {
            throw UnsupportedBackendCapabilityException("image.setImageBuffer", "Remote")
        }
        val pngBytes = try {
            LibPngCodec.encode(buffer)
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            throw UnsupportedBackendCapabilityException("image.setImageBuffer", "Remote")
        }
        if (pngBytes.isEmpty()) {
            throw UnsupportedBackendCapabilityException("image.setImageBuffer", "Remote")
        }
        imageBufferState = buffer
        emitProps(
            RemotePropEntry.ofInt("imageBufferWidth", buffer.width),
            RemotePropEntry.ofInt("imageBufferHeight", buffer.height),
            RemotePropEntry.ofBytes("imageBufferPng", pngBytes)
        )
    }

    fun getImageBuffer(): ImageBuffer? = imageBufferState

    override fun setPlaceholderUrl(url: String?) {
        placeholderUrlState = url
        emitProps(RemotePropEntry.ofString("placeholderUrl", url))
    }

    override fun getPlaceholderUrl(): String? = placeholderUrlState

    override fun setFallbackText(fallback: String?) {
        fallbackTextState = fallback
        emitProps(RemotePropEntry.ofString("fallbackText", fallback))
    }

    override fun setObjectFit(fit: ObjectFit) {
        objectFitState = fit
        emitProps(RemotePropEntry.ofString("objectFit", fit.name))
    }

    override fun getObjectFit(): ObjectFit = objectFitState

    override fun setAntialiasing(enabled: Boolean) {
        antialiasingState = enabled
        emitProps(RemotePropEntry.ofBoolean("antialiasing", enabled))
    }

    override fun isAntialiasing(): Boolean = antialiasingState

    override fun setTintColor(color: RgbaColor?) {
        tintColorState = color
        if (color == null) {
            emitProps(RemotePropEntry.ofNull("tintColorArgb"))
        } else {
            emitProps(RemotePropEntry.ofInt("tintColorArgb", color.toArgbInt()))
        }
    }

    override fun getTintColor(): RgbaColor? = tintColorState

    override fun setTintMode(mode: ImageTintMode) {
        tintModeState = mode
        emitProps(RemotePropEntry.ofString("tintMode", mode.name))
    }

    override fun getTintMode(): ImageTintMode = tintModeState
}
