package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.ext.canvas3d.Canvas3DExtension
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.ext.gpu.GpuTexture
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.nativeimpl.media.Canvas3DNativeImpl
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.roundToInt

/**
 * Unified hardware-accelerated 3D rendering surface supporting Vulkan ([VKContext]) and
 * OpenGL ES 3.0+ / ANGLE / WebGL2 ([GLContext]) backends with explicit [GpuAccelerationPolicy] enforcement.
 */
open class Canvas3D(
    val backend: GpuBackendType = GpuBackendType.VULKAN,
    val acceleration: GpuAccelerationPolicy = GpuAccelerationPolicy.HARDWARE_ONLY,
    val config: Canvas3DConfig = Canvas3DConfig(),
    width: Int = 800,
    height: Int = 600
) : AbstractCanvas<GpuRenderContext>(), FramePresentTarget, ViewportSurfaceProvider, IntrinsicSizeProvider {

    val initialWidth: Int = width.coerceAtLeast(1)
    val initialHeight: Int = height.coerceAtLeast(1)

    val resolvedAcceleration: GpuAcceleration = Canvas3DRegistry.resolveAcceleration(backend, acceleration)

    private var fallbackRenderContext: GpuRenderContext? = null
    private val beforeFramePresentListeners = mutableListOf<(Long, Double) -> Unit>()
    private val viewportSizeListeners = mutableListOf<(Int, Int) -> Unit>()
    private var lastNotifiedBeforePresentFrame: Long = -1L
    private var lastNotifiedViewportW: Int = initialWidth
    private var lastNotifiedViewportH: Int = initialHeight

    private fun explicitWidthPx(): Int? =
        style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }

    private fun explicitHeightPx(): Int? =
        style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }

    override val intrinsicWidth: Int
        get() = (explicitWidthPx() ?: initialWidth).coerceAtLeast(1)

    override val intrinsicHeight: Int
        get() = (explicitHeightPx() ?: initialHeight).coerceAtLeast(1)

    override val viewportWidth: Int
        get() = (
            explicitWidthPx()
                ?: bounds.width.takeIf { it > 0 }
                ?: surfaceWidth.takeIf { it > 0 }
                ?: initialWidth
            ).coerceAtLeast(1)

    override val viewportHeight: Int
        get() = (
            explicitHeightPx()
                ?: bounds.height.takeIf { it > 0 }
                ?: surfaceHeight.takeIf { it > 0 }
                ?: initialHeight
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

    val context: GpuRenderContext?
        get() = resolveRenderingContext()

    val vkContext: VKContext?
        get() = resolveRenderingContext() as? VKContext

    val glContext: GLContext?
        get() = resolveRenderingContext() as? GLContext

    val gpuContext: GpuOffscreenContext
        get() = Canvas3DExtension.acquireGpuOffscreenContext(preferVulkan = backend == GpuBackendType.VULKAN)

    var onSurfaceCreated: ((GpuRenderContext, Int, Int) -> Unit)? = null
        set(value) {
            field = value
            val impl = typedNative<Canvas3DNativeImpl<*>>()
            if (impl != null) {
                impl.setOnSurfaceCreated(value)
            } else if (value != null) {
                resolveRenderingContext()?.let { ctx ->
                    val w = (style.width?.resolvePx()?.roundToInt() ?: initialWidth).coerceAtLeast(1)
                    val h = (style.height?.resolvePx()?.roundToInt() ?: initialHeight).coerceAtLeast(1)
                    value(ctx, w, h)
                }
            }
        }

    var onSurfaceResized: ((GpuRenderContext, Int, Int) -> Unit)? = null
        set(value) {
            field = value
            attachNativeSurfaceResizedHook(typedNative<Canvas3DNativeImpl<*>>())
        }

    private fun attachNativeSurfaceResizedHook(impl: Canvas3DNativeImpl<*>?) {
        impl?.setOnSurfaceResized { ctx, w, h ->
            notifyViewportSizeChangedIfNeeded()
            onSurfaceResized?.invoke(ctx, w, h)
        }
    }

    init {
        style.width = CssLength.px(initialWidth)
        style.height = CssLength.px(initialHeight)
    }

    /**
     * Uploads an [ImageBuffer] into a [GLTexture] on this canvas's [GLContext].
     */
    fun uploadImageBufferTexture(imageBuffer: ImageBuffer): GLTexture {
        val rgba = imageBuffer.toRgba8888()
        val gl = glContext
            ?: throw IllegalStateException("uploadImageBufferTexture requires an active GLContext (backend = OPENGL_ES)")
        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(
            target = GLTextureTarget.TEXTURE_2D,
            level = 0,
            format = GLTextureFormat.RGBA8,
            width = rgba.width,
            height = rgba.height,
            bytes = rgba.bytes
        )
        return tex
    }

    /**
     * Uploads an [ImageBuffer] directly into the `:extensions:graphics:gpu` hardware [GpuOffscreenContext].
     */
    fun uploadGpuTexture(imageBuffer: ImageBuffer): GpuTexture =
        gpuContext.uploadTexture(imageBuffer.toRgba8888())

    /**
     * Synchronizes the logical CSS `style.width` / `style.height` dimensions of this 3D surface
     * and notifies attached [ViewportSurfaceProvider] listeners if the viewport size changed.
     */
    fun syncSurfaceSize(width: Int, height: Int) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        if (explicitWidthPx() != safeW || explicitHeightPx() != safeH) {
            style.width = CssLength.px(safeW)
            style.height = CssLength.px(safeH)
        }
        notifyViewportSizeChangedIfNeeded()
    }

    public override fun resolveRenderingContext(): GpuRenderContext? {
        super.resolveRenderingContext()?.let { return it }
        if (fallbackRenderContext == null) {
            fallbackRenderContext = Canvas3DRegistry.createRenderContext(
                backend = backend,
                accelerationPolicy = acceleration,
                config = config,
                width = (style.width?.resolvePx()?.roundToInt() ?: initialWidth).coerceAtLeast(1),
                height = (style.height?.resolvePx()?.roundToInt() ?: initialHeight).coerceAtLeast(1)
            )
        }
        return fallbackRenderContext
    }

    protected override fun createNativeImpl(factory: NativeFactory): Canvas3DNativeImpl<*> =
        (factory.createExtensionNativeImpl(this) as? Canvas3DNativeImpl<*>)
            ?: Canvas3DRegistry.createCanvas3DNative(this)

    override fun syncStateToNative() {
        super.syncStateToNative()
        val impl = typedNative<Canvas3DNativeImpl<*>>() ?: return
        impl.setOnSurfaceCreated(onSurfaceCreated)
        attachNativeSurfaceResizedHook(impl)
        notifyViewportSizeChangedIfNeeded()
        impl.setOnBeforeFramePresentListener { frameIdx, tsMs ->
            notifyBeforeFramePresent(frameIdx, tsMs)
        }
    }

    companion object {
        fun detectSupport(backend: GpuBackendType): GpuBackendSupport =
            Canvas3DRegistry.detectSupport(backend)
    }
}
