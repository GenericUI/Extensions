package com.nexustools.genericui.web

import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.WebImageBuffer
import com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl
import com.nexustools.genericui.style.css.ComponentStyle
import kotlin.math.roundToInt

/**
 * Web `<canvas>` 2D implementation ([Canvas2DNativeImpl]) whose [ImageBuffer2DContext] operates
 * **directly** on the browser's native 2D rendering context via [WebImageBuffer] without
 * dirty-tracking or manual double-buffer swap overhead.
 */
internal class WebCanvas2DImpl : WebAbstractCanvasImpl<ImageBuffer2DContext>("canvas-2d"), Canvas2DNativeImpl<WebDomElement> {
    val imageBuffer: WebImageBuffer = WebImageBuffer(
        width = getSurfaceWidth().coerceAtLeast(1),
        height = getSurfaceHeight().coerceAtLeast(1),
        doubleBuffer = false,
        initialAntialias = true,
        existingSurfaceElement = nativeWidget
    )

    override fun applyComponentStyle(style: ComponentStyle) {
        super<WebAbstractCanvasImpl>.applyComponentStyle(style)
        val explicitW = style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        val explicitH = style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        if (explicitW != null || explicitH != null) {
            val prevW = getSurfaceWidth()
            val prevH = getSurfaceHeight()
            val nextW = (explicitW ?: prevW).coerceAtLeast(1)
            val nextH = (explicitH ?: prevH).coerceAtLeast(1)
            if (prevW != nextW || prevH != nextH) {
                resizeSurface(nextW, nextH)
            }
            if (imageBuffer.width != nextW || imageBuffer.height != nextH) {
                imageBuffer.resize(nextW, nextH)
            }
        }
    }

    override fun getRenderingContext(): ImageBuffer2DContext {
        val w = getSurfaceWidth().coerceAtLeast(1)
        val h = getSurfaceHeight().coerceAtLeast(1)
        if (imageBuffer.width != w || imageBuffer.height != h) {
            imageBuffer.resize(w, h)
        }
        return imageBuffer.getContext()
    }

    override fun captureFrameToRgba(): ByteArray =
        imageBuffer.readPixelsRgba(0, 0, imageBuffer.width, imageBuffer.height)
}
