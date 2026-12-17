package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GpuRenderContext
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.ScrollCanvas3DNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import kotlin.math.roundToInt

/**
 * System fallback implementation of [ScrollCanvas3DNativeImpl] for non-Web targets (`:desktop`,
 * `:mobile`, `:swing`) where [ScrollCanvas3D] composes a viewport-sized [com.nexustools.genericui.component.media.Canvas3D]
 * with right and bottom scrollbar components (`RangeSlider`).
 */
internal class SystemScrollCanvas3DNativeImpl(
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
    private var lastComputedStyle: ComputedStyle? = null
    private val attributes = linkedMapOf<String, String>()
    private var disposedFlag: Boolean = false

    private var onClickListener: (() -> Unit)? = null
    private var onDoubleClickListener: (() -> Unit)? = null
    private var onContextMenuListener: ((PointerEvent) -> Unit)? = null
    private var onPointerDownListener: ((PointerEvent) -> Unit)? = null
    private var onPointerMoveListener: ((PointerEvent) -> Unit)? = null
    private var onPointerUpListener: ((PointerEvent) -> Unit)? = null
    private var onPointerEnterListener: ((PointerEvent) -> Unit)? = null
    private var onPointerLeaveListener: ((PointerEvent) -> Unit)? = null
    private var onWheelListener: ((WheelEvent) -> Unit)? = null
    private var onKeyDownListener: ((KeyEvent) -> Unit)? = null
    private var onKeyUpListener: ((KeyEvent) -> Unit)? = null

    private var glContextBacking: GLContext? = null
    private var vkContextBacking: VKContext? = null

    override val isDisposed: Boolean
        get() = disposedFlag

    val glContext: GLContext
        get() {
            if (disposedFlag) {
                throw IllegalStateException("SystemScrollCanvas3DNativeImpl is disposed")
            }
            return glContextBacking ?: Canvas3DExtension.createGLContext(config, viewportW, viewportH).also {
                glContextBacking = it
            }
        }

    val vkContext: VKContext
        get() {
            if (disposedFlag) {
                throw IllegalStateException("SystemScrollCanvas3DNativeImpl is disposed")
            }
            return vkContextBacking ?: Canvas3DExtension.createVKContext(config, viewportW, viewportH).also {
                vkContextBacking = it
            }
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
        if (!disposedFlag) {
            (glContextBacking as? DesktopGLContextImpl)?.resizeSurface(viewportW, viewportH)
            (vkContextBacking as? DesktopVKContextImpl)?.resizeSwapchain(viewportW, viewportH)
        }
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
        if (disposedFlag) return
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

    override fun setAttribute(name: String, value: String?) {
        if (value == null) {
            attributes.remove(name)
        } else {
            attributes[name] = value
        }
    }

    fun getAttribute(name: String): String? = attributes[name]

    fun getAttributesSnapshot(): Map<String, String> = LinkedHashMap(attributes)

    fun getOpacity(): Float = opacityVal

    fun getPreferredSize(): Size? = preferredSizeVal

    fun getLastComputedStyle(): ComputedStyle? = lastComputedStyle

    fun isPointerEventsPassThrough(): Boolean = passThrough

    override fun applyComputedStyle(style: ComputedStyle) {
        lastComputedStyle = style
        opacityVal = style.opacity.coerceIn(0f, 1f)
        when {
            style.display == CssDisplay.NONE -> visibleFlag = false
            style.visibility == CssVisibility.HIDDEN || style.visibility == CssVisibility.COLLAPSE -> visibleFlag = false
            style.visibility == CssVisibility.VISIBLE -> visibleFlag = true
        }
        if (style.pointerEvents != null) {
            passThrough = style.pointerEvents == CssPointerEvents.NONE
        }
        val nextW = style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        val nextH = style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        if (nextW != null || nextH != null) {
            val targetW = nextW ?: viewportW
            val targetH = nextH ?: viewportH
            preferredSizeVal = Size(targetW, targetH)
            if (targetW != viewportW || targetH != viewportH) {
                setViewportSize(targetW, targetH)
            }
        }
    }

    override fun getBounds(): Rect = Rect(0, 0, viewportW, viewportH)

    override fun setOnClick(listener: (() -> Unit)?) {
        onClickListener = listener
    }

    override fun setOnDoubleClick(listener: (() -> Unit)?) {
        onDoubleClickListener = listener
    }

    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {
        onContextMenuListener = listener
    }

    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {
        onPointerDownListener = listener
    }

    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {
        onPointerMoveListener = listener
    }

    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {
        onPointerUpListener = listener
    }

    override fun setOnPointerEnter(listener: ((PointerEvent) -> Unit)?) {
        onPointerEnterListener = listener
    }

    override fun setOnPointerLeave(listener: ((PointerEvent) -> Unit)?) {
        onPointerLeaveListener = listener
    }

    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {
        onWheelListener = listener
    }

    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {
        onKeyDownListener = listener
    }

    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {
        onKeyUpListener = listener
    }

    fun dispatchClick(): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onClickListener ?: return false
        listener.invoke()
        return true
    }

    fun dispatchDoubleClick(): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onDoubleClickListener ?: return false
        listener.invoke()
        return true
    }

    fun dispatchContextMenu(event: PointerEvent): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onContextMenuListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchPointerDown(event: PointerEvent): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onPointerDownListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchPointerMove(event: PointerEvent): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onPointerMoveListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchPointerUp(event: PointerEvent): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onPointerUpListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchPointerEnter(event: PointerEvent): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onPointerEnterListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchPointerLeave(event: PointerEvent): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onPointerLeaveListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchWheel(event: WheelEvent): Boolean {
        if (disposedFlag || !enabledFlag || passThrough) return false
        val listener = onWheelListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchKeyDown(event: KeyEvent): Boolean {
        if (disposedFlag || !enabledFlag) return false
        val listener = onKeyDownListener ?: return false
        listener.invoke(event)
        return true
    }

    fun dispatchKeyUp(event: KeyEvent): Boolean {
        if (disposedFlag || !enabledFlag) return false
        val listener = onKeyUpListener ?: return false
        listener.invoke(event)
        return true
    }

    override fun dispose() {
        if (disposedFlag) return
        disposedFlag = true
        scrollListener = null
        vblankCallback = null
        onClickListener = null
        onDoubleClickListener = null
        onContextMenuListener = null
        onPointerDownListener = null
        onPointerMoveListener = null
        onPointerUpListener = null
        onPointerEnterListener = null
        onPointerLeaveListener = null
        onWheelListener = null
        onKeyDownListener = null
        onKeyUpListener = null
        glContextBacking?.let { gl ->
            gl.finish()
            (gl as? Disposable)?.dispose()
        }
        glContextBacking = null
        vkContextBacking?.let { vk ->
            vk.waitIdle()
            (vk as? Disposable)?.dispose()
        }
        vkContextBacking = null
    }
}
