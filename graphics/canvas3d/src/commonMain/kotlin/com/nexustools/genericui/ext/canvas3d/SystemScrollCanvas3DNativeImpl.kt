package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GpuRenderContext
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.ScrollCanvas3DNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle

/**
 * System fallback implementation of [ScrollCanvas3DNativeImpl] for non-Web targets (`:desktop`,
 * `:mobile`, `:swing`) where [ScrollCanvas3D] composes a viewport-sized [com.nexustools.genericui.component.media.Canvas3D]
 * with right and bottom scrollbar components (`RangeSlider`).
 */
class SystemScrollCanvas3DNativeImpl(
    initialViewportWidth: Int = 800,
    initialViewportHeight: Int = 600,
    initialContentWidth: Int = initialViewportWidth,
    initialContentHeight: Int = initialViewportHeight,
    val backend: GpuBackendType = GpuBackendType.VULKAN,
    val acceleration: GpuAccelerationPolicy = GpuAccelerationPolicy.HARDWARE_PREFERRED,
    val config: Canvas3DConfig = Canvas3DConfig()
) : ScrollCanvas3DNativeImpl<Any, GpuRenderContext> {

    override val nativeWidget: Any = "system-scroll-canvas-3d"
    override val componentClassPrefix: String = "scroll-canvas-3d"
    override val isWebScrollContainer: Boolean = false

    private var viewportW: Int = initialViewportWidth.coerceAtLeast(1)
    private var viewportH: Int = initialViewportHeight.coerceAtLeast(1)
    private var contentW: Int = initialContentWidth.coerceAtLeast(1)
    private var contentH: Int = initialContentHeight.coerceAtLeast(1)
    private var currentScrollX: Int = 0
    private var currentScrollY: Int = 0
    private var scrollListener: ((Int, Int) -> Unit)? = null
    private var vblankCallback: ((Double?) -> Unit)? = null
    private var passThrough: Boolean = false
    private var classStr: String = componentClassPrefix
    private var visibleFlag: Boolean = true
    private var enabledFlag: Boolean = true
    private var opacityVal: Float = 1f
    private var tooltipVal: String? = null
    private var preferredSizeVal: Size? = null

    val glContext: GLContext by lazy {
        Canvas3DExtension.createGLContext(config, viewportW, viewportH)
    }

    val vkContext: VKContext by lazy {
        Canvas3DExtension.createVKContext(config, viewportW, viewportH)
    }

    override fun setScrollableContentSize(contentWidth: Int, contentHeight: Int) {
        contentW = contentWidth.coerceAtLeast(1)
        contentH = contentHeight.coerceAtLeast(1)
        val maxX = (contentW - viewportW).coerceAtLeast(0)
        val maxY = (contentH - viewportH).coerceAtLeast(0)
        currentScrollX = currentScrollX.coerceIn(0, maxX)
        currentScrollY = currentScrollY.coerceIn(0, maxY)
    }

    override fun setViewportSize(viewportWidth: Int, viewportHeight: Int) {
        viewportW = viewportWidth.coerceAtLeast(1)
        viewportH = viewportHeight.coerceAtLeast(1)
        val maxX = (contentW - viewportW).coerceAtLeast(0)
        val maxY = (contentH - viewportH).coerceAtLeast(0)
        currentScrollX = currentScrollX.coerceIn(0, maxX)
        currentScrollY = currentScrollY.coerceIn(0, maxY)
    }

    override fun setScrollPosition(scrollX: Int, scrollY: Int) {
        val maxX = (contentW - viewportW).coerceAtLeast(0)
        val maxY = (contentH - viewportH).coerceAtLeast(0)
        val clampedX = scrollX.coerceIn(0, maxX)
        val clampedY = scrollY.coerceIn(0, maxY)
        if (clampedX != currentScrollX || clampedY != currentScrollY) {
            currentScrollX = clampedX
            currentScrollY = clampedY
            scrollListener?.invoke(currentScrollX, currentScrollY)
        }
    }

    override fun getScrollX(): Int = currentScrollX
    override fun getScrollY(): Int = currentScrollY

    override fun setOnScrollListener(listener: ((scrollX: Int, scrollY: Int) -> Unit)?) {
        scrollListener = listener
    }

    override fun getRenderingContext(): GpuRenderContext =
        if (backend == GpuBackendType.VULKAN) vkContext else glContext

    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (explicitTimestampMs: Double?) -> Unit) {
        vblankCallback = if (active) onVBlankFrame else null
    }

    override fun requestSingleRender() {
        vblankCallback?.invoke(null)
    }

    override fun setPointerEventsPassThrough(passThrough: Boolean) {
        this.passThrough = passThrough
    }

    override fun getSurfaceWidth(): Int = viewportW
    override fun getSurfaceHeight(): Int = viewportH
    override fun getDevicePixelRatio(): Float = 1.0f

    override fun captureFrameToRgba(): ByteArray = when (val ctx = getRenderingContext()) {
        is VKContext -> ctx.readPixels(0, 0, viewportW, viewportH)
        is GLContext -> ctx.readPixels(0, 0, viewportW, viewportH, GLReadFormat.RGBA8)
        else -> ByteArray((viewportW * viewportH * 4).coerceAtLeast(4))
    }

    override fun captureFrameToJpeg(quality: Int): ByteArray {
        val w = viewportW.coerceAtLeast(1)
        val h = viewportH.coerceAtLeast(1)
        val rgba = captureFrameToRgba()
        val buf = ImageBuffer(width = w, height = h, pixelFormat = PixelFormat.RGBA_8888, bytes = rgba)
        return ImageLoader.encode(buf, ImageEncodeOptions(format = ImageFormat.JPEG, quality = quality))
    }

    override fun setClass(className: String) { classStr = className }
    override fun getClass(): String = classStr
    override fun addClass(className: String) {
        classStr = "$classStr $className".trim()
    }
    override fun removeClass(className: String) {
        classStr = classStr.split(Regex("\\s+")).filter { it != className }.joinToString(" ")
    }
    override fun hasClass(className: String): Boolean =
        className in classStr.split(Regex("\\s+"))

    override fun setVisible(visible: Boolean) { visibleFlag = visible }
    override fun isVisible(): Boolean = visibleFlag
    override fun setEnabled(enabled: Boolean) { enabledFlag = enabled }
    override fun isEnabled(): Boolean = enabledFlag
    override fun setTooltipText(tooltip: String?) { tooltipVal = tooltip }
    override fun getTooltipText(): String? = tooltipVal
    override fun setAttribute(name: String, value: String?) {}
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun getBounds(): Rect = Rect(0, 0, viewportW, viewportH)
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() {}
}
