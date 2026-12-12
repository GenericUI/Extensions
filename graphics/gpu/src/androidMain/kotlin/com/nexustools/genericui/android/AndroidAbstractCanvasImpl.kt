package com.nexustools.genericui.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.AbstractCanvasNativeImpl

/**
 * Shared Android [AndroidFrameClock] VBlank base implementation for `AndroidCanvas2DImpl`,
 * `AndroidCanvas3DImpl`, `AndroidGLCanvasImpl`, and `AndroidVKCanvasImpl`.
 */
abstract class AndroidAbstractCanvasImpl<C>(
    viewClassName: String = "android.view.View"
) : AndroidBaseNativeImpl(viewClassName, "canvas"), AbstractCanvasNativeImpl<AndroidViewHandle, C> {

    protected var surfaceW: Int = 800
    protected var surfaceH: Int = 600
    protected var vblankLoopActive: Boolean = false
    protected var vblankCallback: ((Double?) -> Unit)? = null
    protected var pointerPassThrough: Boolean = false
    private var activeFrameRegistration: Disposable? = null
    private var frameLoopGeneration: Long = 0L
    private var pendingDeferredRetry: Runnable? = null

    override fun getSurfaceWidth(): Int =
        if (nativeWidget.bounds.width > 0) nativeWidget.bounds.width else surfaceW

    override fun getSurfaceHeight(): Int =
        if (nativeWidget.bounds.height > 0) nativeWidget.bounds.height else surfaceH

    override fun getDevicePixelRatio(): Float =
        nativeWidget.androidView?.resources?.displayMetrics?.density?.takeIf { it > 0f } ?: 1f

    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (deltaSeconds: Double?) -> Unit) {
        vblankLoopActive = active
        vblankCallback = if (active) onVBlankFrame else null
        if (active) {
            scheduleFrameLoop()
        } else {
            cancelFrameLoop()
        }
    }

    override fun requestSingleRender() {
        vblankCallback?.invoke(null)
        onAfterVBlankFrame()
    }

    protected open fun onAfterVBlankFrame() {}

    protected fun isMainLooperAvailable(): Boolean = try {
        val looper = Looper.getMainLooper()
        looper != null && looper.thread != null
    } catch (e: RuntimeException) {
        if (e.message?.contains("not mocked", ignoreCase = true) == true) {
            false
        } else {
            throw e
        }
    }

    protected fun runOnMainThread(block: () -> Unit) {
        val looper = if (isMainLooperAvailable()) Looper.getMainLooper() else null
        val thread = looper?.thread ?: return
        if (Thread.currentThread() === thread) {
            block()
        } else {
            Handler(looper).post(block)
        }
    }

    private fun scheduleFrameLoop() {
        cancelFrameLoop()
        if (!vblankLoopActive) return
        if (!AndroidFrameClockProvider.hasCustomClock() && !isMainLooperAvailable()) {
            return
        }
        val generation = frameLoopGeneration
        requestNextFrame(generation)
    }

    private fun requestNextFrame(generation: Long) {
        if (!vblankLoopActive || generation != frameLoopGeneration) return
        activeFrameRegistration = AndroidFrameClockProvider.getClock().scheduleFrame { timestampMs ->
            if (!vblankLoopActive || generation != frameLoopGeneration) return@scheduleFrame
            vblankCallback?.invoke(timestampMs)
            onAfterVBlankFrame()
            if (vblankLoopActive && generation == frameLoopGeneration) {
                if (!AndroidFrameClockProvider.hasCustomClock() &&
                    (AndroidFrameClockProvider.syntheticImmediateVsyncDetected || AndroidFrameClockProvider.isRobolectricRuntime) &&
                    isMainLooperAvailable()
                ) {
                    val prevRetry = pendingDeferredRetry
                    if (prevRetry != null) {
                        try {
                            Handler(Looper.getMainLooper()).removeCallbacks(prevRetry)
                        } catch (_: Throwable) {
                        }
                    }
                    val retry = Runnable {
                        pendingDeferredRetry = null
                        if (vblankLoopActive && generation == frameLoopGeneration) {
                            requestNextFrame(generation)
                        }
                    }
                    pendingDeferredRetry = retry
                    Handler(Looper.getMainLooper()).postDelayed(retry, 17L)
                } else {
                    requestNextFrame(generation)
                }
            }
        }
    }

    private fun cancelFrameLoop() {
        frameLoopGeneration++
        activeFrameRegistration?.dispose()
        activeFrameRegistration = null
        val retry = pendingDeferredRetry
        pendingDeferredRetry = null
        if (retry != null && isMainLooperAvailable()) {
            try {
                Handler(Looper.getMainLooper()).removeCallbacks(retry)
            } catch (_: Throwable) {
            }
        }
    }

    override fun setPointerEventsPassThrough(passThrough: Boolean) {
        pointerPassThrough = passThrough
        nativeWidget.attributes["pointer-events"] = if (passThrough) "none" else "auto"
    }

    override fun captureFrameToRgba(): ByteArray {
        val w = getSurfaceWidth().coerceAtLeast(1)
        val h = getSurfaceHeight().coerceAtLeast(1)
        val view = nativeWidget.androidView
        if (view != null) {
            val captured = try {
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bmp)
                    if (view.width != w || view.height != h) {
                        view.measure(
                            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
                        )
                        view.layout(0, 0, w, h)
                    }
                    view.draw(canvas)
                    val argb = IntArray(w * h)
                    bmp.getPixels(argb, 0, w, 0, 0, w, h)
                    val rgba = ByteArray(w * h * 4)
                    var i = 0
                    var j = 0
                    while (i < argb.size) {
                        val px = argb[i++]
                        rgba[j++] = ((px ushr 16) and 0xFF).toByte()
                        rgba[j++] = ((px ushr 8) and 0xFF).toByte()
                        rgba[j++] = (px and 0xFF).toByte()
                        rgba[j++] = ((px ushr 24) and 0xFF).toByte()
                    }
                    rgba
                } finally {
                    bmp.recycle()
                }
            } catch (_: Throwable) {
                null
            }
            if (captured != null) return captured
        }
        return ByteArray(w * h * 4)
    }

    override fun captureFrameToJpeg(quality: Int): ByteArray {
        val w = getSurfaceWidth().coerceAtLeast(1)
        val h = getSurfaceHeight().coerceAtLeast(1)
        val rgba = captureFrameToRgba()
        val buf = ImageBuffer(width = w, height = h, pixelFormat = PixelFormat.RGBA_8888, bytes = rgba)
        return ImageLoader.encode(buf, ImageEncodeOptions(format = ImageFormat.JPEG, quality = quality))
    }

    override fun dispose() {
        vblankLoopActive = false
        vblankCallback = null
        cancelFrameLoop()
        super.dispose()
    }
}
