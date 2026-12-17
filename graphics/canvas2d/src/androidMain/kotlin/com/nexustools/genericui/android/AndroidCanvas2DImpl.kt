package com.nexustools.genericui.android

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.SystemGpuImageBuffer
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl
import com.nexustools.genericui.style.css.ComponentStyle
import kotlin.math.roundToInt

/**
 * Android hardware-accelerated `android.view.View` implementation of [Canvas2DNativeImpl]
 * backed by a double-buffered [SystemGpuImageBuffer] (`doubleBuffer = true`) that presents
 * swapped RGBA frames into a native Android `ImageView` surface.
 */
internal class AndroidCanvas2DImpl(
    initialWidth: Int = 800,
    initialHeight: Int = 600
) : AndroidAbstractCanvasImpl<ImageBuffer2DContext>("android.view.View"), Canvas2DNativeImpl<AndroidViewHandle> {

    val imageBuffer: SystemGpuImageBuffer = SystemGpuImageBuffer(
        width = initialWidth.coerceAtLeast(1),
        height = initialHeight.coerceAtLeast(1),
        doubleBuffer = true,
        initialAntialias = true
    )

    private var onSurfaceResizedListener: ((Int, Int) -> Unit)? = null
    private var onBeforeFramePresentListener: ((Long, Double) -> Unit)? = null
    private var presentedFrameCounter: Long = 0L
    private var cachedBitmap: Bitmap? = null
    private var cachedArgbPixels: IntArray = IntArray(0)

    init {
        surfaceW = initialWidth.coerceAtLeast(1)
        surfaceH = initialHeight.coerceAtLeast(1)
        if (isMainLooperAvailable()) {
            val ctx = AndroidViewHandle.activeContext
            if (ctx != null && nativeWidget.androidView == null) {
                try {
                    nativeWidget.androidView = ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_XY
                    }
                } catch (_: RuntimeException) {
                    // Unmocked ImageView in host test environment
                }
            }
        }
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super<AndroidAbstractCanvasImpl>.applyComponentStyle(style)
        val explicitW = style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        val explicitH = style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        if (explicitW != null || explicitH != null) {
            val prevW = getSurfaceWidth()
            val prevH = getSurfaceHeight()
            val nextW = (explicitW ?: prevW).coerceAtLeast(1)
            val nextH = (explicitH ?: prevH).coerceAtLeast(1)
            surfaceW = nextW
            surfaceH = nextH
            if (imageBuffer.width != nextW || imageBuffer.height != nextH) {
                imageBuffer.resize(nextW, nextH)
            }
            if (prevW != nextW || prevH != nextH) {
                onSurfaceResizedListener?.invoke(nextW, nextH)
            }
        }
    }

    override fun setOnSurfaceResizedListener(listener: ((Int, Int) -> Unit)?) {
        onSurfaceResizedListener = listener
    }

    override fun setOnBeforeFramePresentListener(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }

    override fun getRenderingContext(): ImageBuffer2DContext {
        val w = getSurfaceWidth().coerceAtLeast(1)
        val h = getSurfaceHeight().coerceAtLeast(1)
        if (imageBuffer.width != w || imageBuffer.height != h) {
            imageBuffer.resize(w, h)
        }
        return imageBuffer.getContext()
    }

    override fun onAfterVBlankFrame() {
        presentedFrameCounter++
        val nowMs = System.nanoTime() / 1_000_000.0
        onBeforeFramePresentListener?.invoke(presentedFrameCounter, nowMs)
        val ctx2d = getRenderingContext()
        if (ctx2d.imageBuffer.isDirty) {
            ctx2d.swapBuffers()
        }
        presentFrameToAndroidView(ctx2d.width, ctx2d.height, ctx2d.presentFrontBufferRgba())
    }

    private fun presentFrameToAndroidView(w: Int, h: Int, rgba: ByteArray) {
        if (!isMainLooperAvailable() || w <= 0 || h <= 0) return
        val pixelCount = w * h
        if (rgba.size < pixelCount * 4) return

        runOnMainThread {
            try {
                if (nativeWidget.androidView == null) {
                    val ctx = AndroidViewHandle.activeContext
                    if (ctx != null) {
                        nativeWidget.androidView = ImageView(ctx).apply {
                            scaleType = ImageView.ScaleType.FIT_XY
                        }
                    }
                }
                val view = nativeWidget.androidView ?: return@runOnMainThread
                if (cachedArgbPixels.size != pixelCount) {
                    cachedArgbPixels = IntArray(pixelCount)
                }
                val argb = cachedArgbPixels
                var srcIdx = 0
                for (i in 0 until pixelCount) {
                    val r = rgba[srcIdx].toInt() and 0xFF
                    val g = rgba[srcIdx + 1].toInt() and 0xFF
                    val b = rgba[srcIdx + 2].toInt() and 0xFF
                    val a = rgba[srcIdx + 3].toInt() and 0xFF
                    argb[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    srcIdx += 4
                }
                var bmp = cachedBitmap
                if (bmp == null || bmp.width != w || bmp.height != h) {
                    bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    cachedBitmap = bmp
                }
                bmp.setPixels(argb, 0, w, 0, 0, w, h)
                if (view is ImageView) {
                    view.scaleType = ImageView.ScaleType.FIT_XY
                    view.setImageBitmap(bmp)
                } else {
                    view.background = BitmapDrawable(view.resources, bmp)
                }
                view.invalidate()
            } catch (_: RuntimeException) {
                // Unmocked Bitmap/ImageView in host test environment
            }
        }
    }

    override fun captureFrameToRgba(): ByteArray =
        getRenderingContext().presentFrontBufferRgba()

    override fun dispose() {
        cachedBitmap?.recycle()
        cachedBitmap = null
        super.dispose()
    }
}
