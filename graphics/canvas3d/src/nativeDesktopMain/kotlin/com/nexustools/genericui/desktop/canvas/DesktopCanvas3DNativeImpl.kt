package com.nexustools.genericui.desktop.canvas

import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GpuRenderContext
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.ext.canvas3d.OffscreenCanvas3D
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.desktop.DesktopAngleGlesGpuContext
import com.nexustools.genericui.ext.gpu.desktop.DesktopGpuDynamicLoader
import com.nexustools.genericui.ext.gpu.desktop.DesktopGpuProvider
import com.nexustools.genericui.ext.gpu.desktop.DesktopVulkanGpuContext
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibJpegCodec
import com.nexustools.genericui.nativeimpl.media.Canvas3DNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import kotlinx.coroutines.CancellationException
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared desktop base implementation of [Canvas3DNativeImpl] backed by [DesktopVKContextImpl] /
 * [DesktopGLContextImpl] and `:extensions:graphics:canvas3d`'s hardware-accelerated double-buffered
 * [OffscreenCanvas3D], presenting rendered frames via [DesktopInteractiveSurfaceSpec].
 */
internal open class DesktopCanvas3DNativeImpl<out W : DesktopNativeWidget>(
    nativeWidget: W,
    override val config: Canvas3DConfig = Canvas3DConfig(),
    override val activeBackend: GpuBackendType = GpuBackendType.VULKAN,
    override val activeAcceleration: GpuAcceleration = GpuAcceleration.HARDWARE,
    initialWidth: Int = 800,
    initialHeight: Int = 600
) : DesktopBaseNativeImpl<W>(nativeWidget, "canvas-3d"), Canvas3DNativeImpl<W> {

    protected var logicalWidth: Int = initialWidth.coerceAtLeast(1)
    protected var logicalHeight: Int = initialHeight.coerceAtLeast(1)

    private fun computeInternalSurfaceDimensions(w: Int, h: Int): Pair<Int, Int> {
        return w.coerceAtLeast(1) to h.coerceAtLeast(1)
    }

    protected var surfaceW: Int = computeInternalSurfaceDimensions(logicalWidth, logicalHeight).first
    protected var surfaceH: Int = computeInternalSurfaceDimensions(logicalWidth, logicalHeight).second

    val offscreenCanvas3D: OffscreenCanvas3D = OffscreenCanvas3D(
        width = surfaceW,
        height = surfaceH,
        preferVulkan = activeBackend == GpuBackendType.VULKAN,
        config = config,
        gpuContext = if (activeAcceleration == GpuAcceleration.SOFTWARE) {
            if (activeBackend == GpuBackendType.VULKAN) {
                DesktopVulkanGpuContext(
                    DesktopVKContextImpl(
                        config = config.vulkan,
                        initialWidth = surfaceW,
                        initialHeight = surfaceH,
                        contextInfo = DesktopGpuDynamicLoader.queryVulkanContextInfo(
                            acceleration = GpuAcceleration.SOFTWARE,
                            apiVersion = config.vulkan.apiVersion
                        )
                    )
                )
            } else {
                DesktopAngleGlesGpuContext(
                    DesktopGLContextImpl(
                        config = config.gl,
                        initialWidth = surfaceW,
                        initialHeight = surfaceH,
                        contextInfo = DesktopGpuDynamicLoader.queryAngleContextInfo(
                            acceleration = GpuAcceleration.SOFTWARE,
                            version = config.gl.version
                        )
                    )
                )
            }
        } else {
            DesktopGpuProvider.acquireDesktopContext(preferVulkan = activeBackend == GpuBackendType.VULKAN)
        }
    )

    protected val renderContext: GpuRenderContext = when (activeBackend) {
        GpuBackendType.VULKAN -> DesktopVKContextImpl(
            config = config.vulkan,
            initialWidth = surfaceW,
            initialHeight = surfaceH,
            contextInfo = DesktopGpuDynamicLoader.queryVulkanContextInfo(
                acceleration = activeAcceleration,
                apiVersion = config.vulkan.apiVersion
            )
        )
        GpuBackendType.OPENGL_ES -> DesktopGLContextImpl(
            config = config.gl,
            initialWidth = surfaceW,
            initialHeight = surfaceH,
            contextInfo = DesktopGpuDynamicLoader.queryAngleContextInfo(
                acceleration = activeAcceleration,
                version = config.gl.version
            )
        ).apply {
            fixedSurfaceDimensions = true
        }
    }

    override val vkContext: VKContext?
        get() = renderContext as? VKContext

    override val glContext: GLContext?
        get() = renderContext as? GLContext

    protected var vblankActive: Boolean = false
    protected var vblankCallback: ((Double?) -> Unit)? = null
    protected var onSurfaceCreatedListener: ((GpuRenderContext, Int, Int) -> Unit)? = null
    protected var onSurfaceResizedListener: ((GpuRenderContext, Int, Int) -> Unit)? = null
    private var onBeforeFramePresentListener: ((Long, Double) -> Unit)? = null

    private fun applySurfaceResize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        if (w == logicalWidth && h == logicalHeight) return
        logicalWidth = w
        logicalHeight = h
        val (targetW, targetH) = computeInternalSurfaceDimensions(w, h)
        if (targetW != surfaceW || targetH != surfaceH) {
            surfaceW = targetW
            surfaceH = targetH
            offscreenCanvas3D.resize(targetW, targetH)
            when (val ctx = renderContext) {
                is DesktopGLContextImpl -> ctx.resizeSurface(targetW, targetH)
                is DesktopVKContextImpl -> ctx.resizeSwapchain(targetW, targetH)
                else -> {}
            }
        }
        onSurfaceResizedListener?.invoke(renderContext, logicalWidth, logicalHeight)
    }

    init {
        nativeWidget.attributes["offscreenCanvas3D"] = offscreenCanvas3D
        nativeWidget.attributes["preferHardwareStretchBlit"] = true
        DesktopInteractiveSurfaceSpec(
            surfaceWidth = { offscreenCanvas3D.width },
            surfaceHeight = { offscreenCanvas3D.height },
            swapCount = { offscreenCanvas3D.swapCount },
            captureBgra = { offscreenCanvas3D.presentFrontBufferBgra() },
            captureRgba = { offscreenCanvas3D.presentFrontBufferRgba() },
            resizeSurface = { w, h ->
                applySurfaceResize(w, h)
            },
            preferHardwareStretchBlit = true,
            suppressDefaultBorder = true,
            isActivelyPresenting = { vblankActive || offscreenCanvas3D.swapCount > 0L },
            onBeforePresentFrame = { sc, ts ->
                onBeforeFramePresentListener?.invoke(sc, ts ?: 0.0)
            },
            backdropColor = RgbaColor.BLACK,
            paintOpaqueBackdrop = true
        ).attachTo(nativeWidget)
    }

    fun setSize(width: Int, height: Int) {
        applySurfaceResize(width, height)
    }

    fun onBoundsChanged(width: Int, height: Int) {
        applySurfaceResize(width, height)
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super<DesktopBaseNativeImpl>.applyComponentStyle(style)
        val explicitW = style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        val explicitH = style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        if (explicitW != null || explicitH != null) {
            applySurfaceResize(
                (explicitW ?: logicalWidth).coerceAtLeast(1),
                (explicitH ?: logicalHeight).coerceAtLeast(1)
            )
        }
    }

    override fun getRenderingContext(): GpuRenderContext = renderContext

    override fun setOnSurfaceCreated(listener: ((GpuRenderContext, Int, Int) -> Unit)?) {
        onSurfaceCreatedListener = listener
        listener?.invoke(renderContext, logicalWidth, logicalHeight)
        if (vblankActive && offscreenCanvas3D.swapCount == 0L) {
            try {
                vblankCallback?.invoke(16.0)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                // Initial VBlank prime is best-effort until host surface presents.
            }
        }
    }

    override fun setOnSurfaceResized(listener: ((GpuRenderContext, Int, Int) -> Unit)?) {
        onSurfaceResizedListener = listener
    }

    override fun setOnBeforeFramePresentListener(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }

    private fun presentRenderedContextToOffscreenSurface(timestampMs: Double? = null) {
        val nextSwap = offscreenCanvas3D.swapCount + 1L
        onBeforeFramePresentListener?.invoke(nextSwap, timestampMs ?: 0.0)
        nativeWidget.interactiveSurfaceSpec?.dispatchBeforePresentFrame(nextSwap, timestampMs)
        when (val ctx = renderContext) {
            is DesktopGLContextImpl -> {
                val dstRgba = offscreenCanvas3D.surface.frontBuffer.bytes
                val dstBgra = offscreenCanvas3D.surface.ensureFrontBgraBuffer()
                if (ctx.readPixelsIntoBgraAndRgba(dstBgra, dstRgba) > 0) {
                    offscreenCanvas3D.surface.markDirectFrontPresentCompleted()
                    return
                }
            }
            is DesktopVKContextImpl -> {
                val dstRgba = offscreenCanvas3D.surface.frontBuffer.bytes
                val dstBgra = offscreenCanvas3D.surface.ensureFrontBgraBuffer()
                if (ctx.readPixelsIntoBgraAndRgba(dstBgra, dstRgba) > 0) {
                    offscreenCanvas3D.surface.markDirectFrontPresentCompleted()
                    return
                }
            }
            is GLContext -> {
                val dst = offscreenCanvas3D.surface.backBuffer.bytes
                val rgba = ctx.readPixels(0, 0, surfaceW, surfaceH, GLReadFormat.RGBA8)
                val copyLen = min(rgba.size, dst.size)
                if (copyLen > 0) {
                    rgba.copyInto(dst, 0, 0, copyLen)
                    offscreenCanvas3D.surface.markBackBufferDirty()
                }
            }
            is VKContext -> {
                val dst = offscreenCanvas3D.surface.backBuffer.bytes
                val rgba = ctx.readPixels(0, 0, surfaceW, surfaceH)
                val copyLen = min(rgba.size, dst.size)
                if (copyLen > 0) {
                    rgba.copyInto(dst, 0, 0, copyLen)
                    offscreenCanvas3D.surface.markBackBufferDirty()
                }
            }
            else -> {}
        }
        offscreenCanvas3D.swapBuffers()
    }

    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (explicitTimestampMs: Double?) -> Unit) {
        vblankActive = active
        val doubleBufferedCallback: (Double?) -> Unit = { ts ->
            onVBlankFrame(ts)
            presentRenderedContextToOffscreenSurface(ts)
        }
        vblankCallback = if (active) doubleBufferedCallback else null
        if (active) {
            nativeWidget.attributes["vblankDispatch"] = doubleBufferedCallback
            if (offscreenCanvas3D.swapCount == 0L) {
                try {
                    doubleBufferedCallback(16.0)
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Error) {
                    throw err
                } catch (_: Exception) {
                    // Initial VBlank frame failure is isolated from loop registration.
                }
            }
        } else {
            nativeWidget.attributes.remove("vblankDispatch")
        }
    }

    override fun requestSingleRender() {
        vblankCallback?.invoke(null)
        presentRenderedContextToOffscreenSurface(null)
    }

    override fun setPointerEventsPassThrough(passThrough: Boolean) {
        nativeWidget.attributes["pointerEventsPassThrough"] = passThrough
    }

    override fun getSurfaceWidth(): Int = logicalWidth

    override fun getSurfaceHeight(): Int = logicalHeight

    override fun getDevicePixelRatio(): Float = 1.0f

    override fun captureFrameToRgba(): ByteArray = when (val ctx = renderContext) {
        is GLContext -> ctx.readPixels(0, 0, surfaceW, surfaceH, GLReadFormat.RGBA8)
        is VKContext -> ctx.readPixels(0, 0, surfaceW, surfaceH)
        else -> offscreenCanvas3D.presentFrontBufferRgba()
    }

    override fun captureFrameToJpeg(quality: Int): ByteArray {
        val rgba = captureFrameToRgba()
        val buf = ImageBuffer(surfaceW, surfaceH, PixelFormat.RGBA_8888, bytes = rgba)
        return LibJpegCodec.encode(buf, quality)
    }
}
