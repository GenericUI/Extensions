package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.ext.canvas2d.Canvas2DExtension
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferDirtyListener
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.roundToInt

/**
 * Dedicated 2D vector and pixel drawing canvas extending [AbstractCanvas], backed by a
 * double-buffered `:extensions:graphics:imageprocessing` [ImageBuffer] (`doubleBuffer = true` by default).
 *
 * - Provides [getContext] (`canvas2D.getContext()`) returning an instance of [ImageBuffer2DContext]
 *   directly (`imageBuffer.getContext()`).
 * - On **System targets** (`systemMain`), attaches an [ImageBufferDirtyListener] to [imageBuffer]
 *   so that when [imageBuffer] is dirtied:
 *   - Inside a VBlank callback (`VBlankWatcher.isInVBlankCallback == true`), the double-buffered
 *     surface swaps and presents immediately at the end of that VBlank callback.
 *   - Outside a VBlank callback (`VBlankWatcher.isInVBlankCallback == false`), the double-buffered
 *     surface schedules a swap and presentation on the next VBlank tick.
 * - On **Web** (`:extensions:graphics:imageprocessing` / `:extensions:graphics:canvas2d`), dirty tracking and
 *   manual buffer swapping are disabled (`enableDirtyTracking = false`) because HTML5 `<canvas>`
 *   natively double-buffers and composites automatically.
 */
open class Canvas2D(
    width: Int = 800,
    height: Int = 600,
    val doubleBuffer: Boolean = true,
    initialAntialias: Boolean = true
) : AbstractCanvas<ImageBuffer2DContext>(), FramePresentTarget, ViewportSurfaceProvider, IntrinsicSizeProvider {

    val initialWidth: Int = width.coerceAtLeast(1)
    val initialHeight: Int = height.coerceAtLeast(1)
    internal var targetPixelWidth: Int = initialWidth
    internal var targetPixelHeight: Int = initialHeight

    private var backingImageBuffer: ImageBuffer? = null
    private var attachedDirtyBuffer: ImageBuffer? = null
    private var pendingPresentationScheduled: Boolean = false
    private val beforeFramePresentListeners = mutableListOf<(Long, Double) -> Unit>()
    private val viewportSizeListeners = mutableListOf<(Int, Int) -> Unit>()
    private var lastNotifiedBeforePresentFrame: Long = -1L
    private var lastNotifiedViewportW: Int = initialWidth
    private var lastNotifiedViewportH: Int = initialHeight

    override val intrinsicWidth: Int
        get() = (explicitWidthPx() ?: backingImageBuffer?.width ?: targetPixelWidth).coerceAtLeast(1)

    override val intrinsicHeight: Int
        get() = (explicitHeightPx() ?: backingImageBuffer?.height ?: targetPixelHeight).coerceAtLeast(1)

    override val viewportWidth: Int
        get() = (
            explicitWidthPx()
                ?: surfaceWidth.takeIf { it > 0 }
                ?: bounds.width.takeIf { it > 0 }
                ?: targetPixelWidth
            ).coerceAtLeast(1)

    override val viewportHeight: Int
        get() = (
            explicitHeightPx()
                ?: surfaceHeight.takeIf { it > 0 }
                ?: bounds.height.takeIf { it > 0 }
                ?: targetPixelHeight
            ).coerceAtLeast(1)

    override val viewportExcludesScrollbars: Boolean
        get() = false

    override fun addViewportSizeListener(listener: (width: Int, height: Int) -> Unit): Disposable {
        if (listener !in viewportSizeListeners) {
            viewportSizeListeners.add(listener)
        }
        return object : Disposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                if (isDisposed) return
                isDisposed = true
                viewportSizeListeners.remove(listener)
            }
        }
    }

    private fun notifyViewportSizeChangedIfNeeded() {
        val w = viewportWidth
        val h = viewportHeight
        if (w == lastNotifiedViewportW && h == lastNotifiedViewportH) return
        lastNotifiedViewportW = w
        lastNotifiedViewportH = h
        if (viewportSizeListeners.isNotEmpty()) {
            for (listener in viewportSizeListeners.toList()) {
                listener(w, h)
            }
        }
    }

    /**
     * Optional hook invoked whenever the double-buffered surface is swapped and presented.
     */
    var onSurfacePresented: (() -> Unit)? = null

    /**
     * Counter of automatic or explicit surface presentations.
     */
    final override var presentedFrameCount: Long = 0L
        private set

    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        if (listener !in beforeFramePresentListeners) {
            beforeFramePresentListeners.add(listener)
        }
    }

    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        beforeFramePresentListeners.remove(listener)
    }

    internal fun notifyBeforeFramePresent(frameIndex: Long, timestampMs: Double = 0.0) {
        if (frameIndex > presentedFrameCount) {
            presentedFrameCount = frameIndex
        }
        if (frameIndex == lastNotifiedBeforePresentFrame) return
        lastNotifiedBeforePresentFrame = frameIndex
        if (beforeFramePresentListeners.isNotEmpty()) {
            for (listener in beforeFramePresentListeners.toList()) {
                listener(frameIndex, timestampMs)
            }
        }
    }

    private val dirtyListener = ImageBufferDirtyListener { _, _, _, _, _ ->
        if (!pendingPresentationScheduled) {
            pendingPresentationScheduled = true
            VBlankWatcher.notifySurfaceDirty {
                pendingPresentationScheduled = false
                presentDirtySurface()
            }
        }
    }

    /**
     * Smooth edge antialiasing and bilinear texture filtering (`true` by default).
     */
    var antialias: Boolean = initialAntialias
        set(value) {
            field = value
            super.resolveRenderingContext()?.antialias = value
            backingImageBuffer?.getContext()?.antialias = value
        }

    private fun explicitWidthPx(): Int? =
        style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }

    private fun explicitHeightPx(): Int? =
        style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }

    /**
     * The `:extensions:graphics:imageprocessing` [ImageBuffer] surface backing this [Canvas2D].
     */
    val imageBuffer: ImageBuffer
        get() {
            super.resolveRenderingContext()?.imageBuffer?.let { nativeBuf ->
                ensureDirtyListenerAttached(nativeBuf)
                return nativeBuf
            }
            val safeW = (explicitWidthPx() ?: targetPixelWidth).coerceAtLeast(1)
            val safeH = (explicitHeightPx() ?: targetPixelHeight).coerceAtLeast(1)
            val existing = backingImageBuffer
            if (existing != null) {
                if (existing.width != safeW || existing.height != safeH) {
                    existing.resize(safeW, safeH)
                }
                ensureDirtyListenerAttached(existing)
                return existing
            }
            return Canvas2DExtension.createImageBuffer(
                width = safeW,
                height = safeH,
                doubleBuffer = doubleBuffer,
                antialias = antialias
            ).also {
                backingImageBuffer = it
                ensureDirtyListenerAttached(it)
            }
        }

    init {
        style.width = CssLength.px(width)
        style.height = CssLength.px(height)
    }

    private fun ensureDirtyListenerAttached(buffer: ImageBuffer) {
        if (attachedDirtyBuffer === buffer) return
        attachedDirtyBuffer?.removeDirtyListener(dirtyListener)
        attachedDirtyBuffer = buffer
        buffer.addDirtyListener(dirtyListener)
    }

    private fun presentDirtySurface() {
        canvasRenderLock.withLock {
            val buf = attachedDirtyBuffer ?: backingImageBuffer ?: super.resolveRenderingContext()?.imageBuffer ?: return@withLock
            val nextFrame = presentedFrameCount + 1L
            presentedFrameCount = nextFrame
            notifyBeforeFramePresent(nextFrame, 0.0)
            buf.swapBuffers()
            onSurfacePresented?.invoke()
        }
    }

    /**
     * Fetches the [ImageBuffer2DContext] operating directly on [imageBuffer].
     */
    fun getContext(): ImageBuffer2DContext =
        resolveRenderingContext() ?: imageBuffer.getContext()

    /**
     * Flushes / swaps the underlying [imageBuffer] surface.
     */
    fun swapBuffers() {
        canvasRenderLock.withLock {
            pendingPresentationScheduled = false
            val nextFrame = presentedFrameCount + 1L
            presentedFrameCount = nextFrame
            notifyBeforeFramePresent(nextFrame, 0.0)
            imageBuffer.swapBuffers()
            onSurfacePresented?.invoke()
        }
    }

    /**
     * Draws an [com.nexustools.genericui.image.ImageBuffer] directly onto this 2D canvas surface at `(dx, dy)` using `:extensions:graphics:imageprocessing`.
     */
    fun drawImage(buffer: com.nexustools.genericui.image.ImageBuffer, dx: Float = 0f, dy: Float = 0f) {
        canvasRenderLock.withLock {
            val ctx = resolveRenderingContext() ?: return@withLock
            Canvas2DExtension.drawImage(ctx, buffer, dx, dy)
        }
    }

    /**
     * Extracts the current 2D canvas framebuffer as an [com.nexustools.genericui.image.ImageBuffer] via `:extensions:graphics:imageprocessing`.
     */
    fun toImageBuffer(): com.nexustools.genericui.image.ImageBuffer = canvasRenderLock.withLock {
        val ctx = resolveRenderingContext()
            ?: return@withLock com.nexustools.genericui.image.ImageBuffer(surfaceWidth.coerceAtLeast(1), surfaceHeight.coerceAtLeast(1))
        return@withLock Canvas2DExtension.extractImageBuffer(ctx, 0, 0, ctx.width, ctx.height)
    }

    /**
     * Exports the current 2D canvas framebuffer as a [com.nexustools.genericui.image.ImageBuffer].
     */
    fun exportImage(): com.nexustools.genericui.image.ImageBuffer = toImageBuffer()

    /**
     * Exports the current 2D canvas framebuffer encoded according to [options].
     */
    fun exportImageBytes(options: ImageEncodeOptions = ImageEncodeOptions()): ByteArray =
        ImageLoader.encode(exportImage(), options)

    /**
     * Returns `true` when this surface is backed by an attached platform `Canvas2DNativeImpl`.
     */
    fun hasNativeRenderingContext(): Boolean =
        readFromNativeUi<Canvas2DNativeImpl<*>, Boolean>(false) { it.getRenderingContext() != null }

    /**
     * Synchronizes both the logical CSS `style.width`/`style.height` and the underlying [imageBuffer] surface dimensions.
     */
    fun syncSurfaceSize(width: Int, height: Int) {
        canvasRenderLock.withLock {
            val safeW = width.coerceAtLeast(1)
            val safeH = height.coerceAtLeast(1)
            targetPixelWidth = safeW
            targetPixelHeight = safeH
            if (explicitWidthPx() != safeW || explicitHeightPx() != safeH) {
                style.width = CssLength.px(safeW)
                style.height = CssLength.px(safeH)
            }
            val ctx = resolveRenderingContext()
            if (ctx != null && (ctx.width != safeW || ctx.height != safeH)) {
                ctx.resizeSurface(safeW, safeH)
            }
            notifyViewportSizeChangedIfNeeded()
        }
    }

    public override fun resolveRenderingContext(): ImageBuffer2DContext? {
        super.resolveRenderingContext()?.let {
            it.antialias = antialias
            ensureDirtyListenerAttached(it.imageBuffer)
            return it
        }
        return imageBuffer.getContext().also {
            it.antialias = antialias
        }
    }

    protected override fun createNativeImpl(factory: NativeFactory): Canvas2DNativeImpl<*> =
        (factory.createExtensionNativeImpl(this) as? Canvas2DNativeImpl<*>)
            ?: Canvas2DExtension.createCanvas2DNative(
                width = (explicitWidthPx() ?: 800).coerceAtLeast(1),
                height = (explicitHeightPx() ?: 600).coerceAtLeast(1)
            )

    override fun syncStateToNative() {
        super.syncStateToNative()
        val impl = typedNative<Canvas2DNativeImpl<*>>() ?: return
        impl.setOnBeforeFramePresentListener { frameIdx, tsMs ->
            notifyBeforeFramePresent(frameIdx, tsMs)
        }
        impl.setOnSurfaceResizedListener { w, h ->
            targetPixelWidth = w.coerceAtLeast(1)
            targetPixelHeight = h.coerceAtLeast(1)
            notifyViewportSizeChangedIfNeeded()
        }
        notifyViewportSizeChangedIfNeeded()
        val nativeCtx = impl.getRenderingContext()
        val preAttachBuf = backingImageBuffer
        if (preAttachBuf != null && preAttachBuf !== nativeCtx.imageBuffer) {
            if (preAttachBuf.isDirty || preAttachBuf.flushCount > 0L) {
                val targetW = (explicitWidthPx() ?: preAttachBuf.width).coerceAtLeast(1)
                val targetH = (explicitHeightPx() ?: preAttachBuf.height).coerceAtLeast(1)
                if (nativeCtx.width != targetW || nativeCtx.height != targetH) {
                    nativeCtx.resizeSurface(targetW, targetH)
                }
                val rgba = preAttachBuf.directRgbaBytes()
                if (rgba.size == preAttachBuf.width * preAttachBuf.height * 4) {
                    nativeCtx.imageBuffer.writePixelsRgba(rgba, preAttachBuf.width, preAttachBuf.height, 0, 0)
                    if (preAttachBuf.flushCount > 0L) {
                        nativeCtx.imageBuffer.flush()
                    }
                }
            }
            backingImageBuffer = null
        }
        ensureDirtyListenerAttached(nativeCtx.imageBuffer)
    }
}
