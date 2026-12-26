package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GpuRenderContext
import com.nexustools.genericui.component.media.VBlankRenderCallback
import com.nexustools.genericui.component.media.VBlankSubscription
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.nativeimpl.media.ScrollCanvas3DNativeImpl
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import kotlin.math.roundToInt

/**
 * Scrollable 3D canvas supporting Vulkan and OpenGL ES via [Canvas3D] with a
 * configurable virtual content size ([contentWidth] x [contentHeight]) where **the actual hardware/HTML
 * 3D `<canvas>` only fills the visible viewport ([viewportWidth] x [viewportHeight]) and scrolling is
 * simulated** via [onScroll] / [ScrollCanvas3DListener].
 */
open class ScrollCanvas3D(
    viewportWidth: Int = 800,
    viewportHeight: Int = 600,
    contentWidth: Int = viewportWidth,
    contentHeight: Int = viewportHeight,
    val backend: GpuBackendType = GpuBackendType.VULKAN,
    val acceleration: GpuAccelerationPolicy = GpuAccelerationPolicy.HARDWARE_ONLY,
    val config: Canvas3DConfig = Canvas3DConfig(),
    val viewportCanvas: Canvas3D = Canvas3D(
        backend = backend,
        acceleration = acceleration,
        config = config,
        width = viewportWidth.coerceAtLeast(1),
        height = viewportHeight.coerceAtLeast(1)
    )
) : AbstractContainer("scroll-canvas-3d"), FramePresentTarget, ViewportSurfaceProvider, IntrinsicSizeProvider {

    private var currentViewportWidth: Int = viewportWidth.coerceAtLeast(1)
    private var currentViewportHeight: Int = viewportHeight.coerceAtLeast(1)
    private var currentContentWidth: Int = contentWidth.coerceAtLeast(1)
    private var currentContentHeight: Int = contentHeight.coerceAtLeast(1)

    /**
     * Vertical scrollbar component placed at the right on System implementations.
     */
    val rightScrollBar: RangeSlider = RangeSlider(
        minValue = 0.0,
        maxValue = (currentContentHeight - currentViewportHeight).coerceAtLeast(0).toDouble(),
        min = 0.0,
        max = (currentContentHeight - currentViewportHeight).coerceAtLeast(0).toDouble(),
        step = 1.0
    ).also {
        it.addClass("scroll-canvas-scrollbar-right")
        it.setAttribute("data-orientation", "vertical")
        it.isEnabled = (currentContentHeight - currentViewportHeight) > 0
    }

    /**
     * Horizontal scrollbar component placed at the bottom on System implementations.
     */
    val bottomScrollBar: RangeSlider = RangeSlider(
        minValue = 0.0,
        maxValue = (currentContentWidth - currentViewportWidth).coerceAtLeast(0).toDouble(),
        min = 0.0,
        max = (currentContentWidth - currentViewportWidth).coerceAtLeast(0).toDouble(),
        step = 1.0
    ).also {
        it.addClass("scroll-canvas-scrollbar-bottom")
        it.setAttribute("data-orientation", "horizontal")
        it.isEnabled = (currentContentWidth - currentViewportWidth) > 0
    }

    override var viewportWidth: Int
        get() = currentViewportWidth
        set(value) {
            setViewportSize(value, currentViewportHeight)
        }

    override var viewportHeight: Int
        get() = currentViewportHeight
        set(value) {
            setViewportSize(currentViewportWidth, value)
        }

    override val viewportExcludesScrollbars: Boolean
        get() = true

    override val intrinsicWidth: Int
        get() = currentViewportWidth

    override val intrinsicHeight: Int
        get() = currentViewportHeight

    var contentWidth: Int
        get() = currentContentWidth
        set(value) {
            setContentSize(value, currentContentHeight)
        }

    var contentHeight: Int
        get() = currentContentHeight
        set(value) {
            setContentSize(currentContentWidth, value)
        }

    private var scrollXState: Int = 0
    private var scrollYState: Int = 0

    override val scrollX: Int
        get() = scrollXState

    override val scrollY: Int
        get() = scrollYState

    val maxScrollX: Int
        get() = (currentContentWidth - currentViewportWidth).coerceAtLeast(0)

    val maxScrollY: Int
        get() = (currentContentHeight - currentViewportHeight).coerceAtLeast(0)

    val surfaceWidth: Int
        get() = currentViewportWidth

    val surfaceHeight: Int
        get() = currentViewportHeight

    override val presentedFrameCount: Long
        get() = viewportCanvas.presentedFrameCount

    private val scrollListeners = mutableListOf<ScrollCanvas3DListener>()
    private val viewportSizeListeners = mutableListOf<(Int, Int) -> Unit>()
    private var isSyncingScrollBars: Boolean = false
    private var explicitScrollNative: ScrollCanvas3DNativeImpl<*, *>? = null

    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        viewportCanvas.addBeforeFramePresentListener(listener)
    }

    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        viewportCanvas.removeBeforeFramePresentListener(listener)
    }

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

    private fun notifyViewportSizeChanged() {
        if (viewportSizeListeners.isNotEmpty()) {
            val w = currentViewportWidth
            val h = currentViewportHeight
            for (listener in viewportSizeListeners.toList()) {
                listener(w, h)
            }
        }
    }

    init {
        htmlTag = "genericui:scrollcanvas3d"
        style.width = CssLength.px(currentViewportWidth)
        style.height = CssLength.px(currentViewportHeight)
        viewportCanvas.style.width = CssLength.px(currentViewportWidth)
        viewportCanvas.style.height = CssLength.px(currentViewportHeight)

        addChild(viewportCanvas)
        addChild(rightScrollBar)
        addChild(bottomScrollBar)

        rightScrollBar.onValueChanged = { newValue ->
            if (!isSyncingScrollBars) {
                scrollTo(scrollX, newValue.roundToInt())
            }
        }
        bottomScrollBar.onValueChanged = { newValue ->
            if (!isSyncingScrollBars) {
                scrollTo(newValue.roundToInt(), scrollY)
            }
        }

        val wheelHandler: (WheelEvent) -> Unit = { event ->
            handleWheelEvent(event)
        }
        onWheel = wheelHandler
        viewportCanvas.onWheel = wheelHandler
    }

    /**
     * Updates the virtual scrollable content dimensions (`contentWidth` x `contentHeight`) without
     * resizing the physical 3D [viewportCanvas] swapchain (`viewportWidth` x `viewportHeight`).
     */
    fun setContentSize(width: Int, height: Int) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val changed = safeW != currentContentWidth || safeH != currentContentHeight
        currentContentWidth = safeW
        currentContentHeight = safeH

        val clampedX = scrollX.coerceIn(0, maxScrollX)
        val clampedY = scrollY.coerceIn(0, maxScrollY)
        val scrollChanged = clampedX != scrollX || clampedY != scrollY
        scrollXState = clampedX
        scrollYState = clampedY

        syncScrollBarRangesAndValues()
        activeScrollNative()?.let { impl ->
            val cw = currentContentWidth
            val ch = currentContentHeight
            val sx = scrollX
            val sy = scrollY
            GenericUiThreading.runOnUi {
                impl.setScrollableContentSize(cw, ch)
                impl.setScrollPosition(sx, sy)
            }
        }
        if (changed || scrollChanged) {
            dispatchScrollChanged()
        }
    }

    /**
     * Updates the visible viewport dimensions (`viewportWidth` x `viewportHeight`), resizing
     * the physical 3D [viewportCanvas] swapchain to match the viewport while preserving virtual
     * [contentWidth] x [contentHeight].
     */
    fun setViewportSize(width: Int, height: Int) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val changed = safeW != currentViewportWidth || safeH != currentViewportHeight
        currentViewportWidth = safeW
        currentViewportHeight = safeH
        style.width = CssLength.px(safeW)
        style.height = CssLength.px(safeH)
        viewportCanvas.style.width = CssLength.px(safeW)
        viewportCanvas.style.height = CssLength.px(safeH)

        val clampedX = scrollX.coerceIn(0, maxScrollX)
        val clampedY = scrollY.coerceIn(0, maxScrollY)
        val scrollChanged = clampedX != scrollX || clampedY != scrollY
        scrollXState = clampedX
        scrollYState = clampedY

        syncScrollBarRangesAndValues()
        activeScrollNative()?.let { impl ->
            val vw = currentViewportWidth
            val vh = currentViewportHeight
            val sx = scrollX
            val sy = scrollY
            GenericUiThreading.runOnUi {
                impl.setViewportSize(vw, vh)
                impl.setScrollPosition(sx, sy)
            }
        }
        if (changed) {
            notifyViewportSizeChanged()
        }
        if (changed || scrollChanged) {
            dispatchScrollChanged()
        }
    }

    /**
     * Scrolls the simulated viewport to `(x, y)` (clamped to `[0 .. maxScrollX]` and `[0 .. maxScrollY]`),
     * synchronizes the right and bottom scrollbars (or Web scroll container), and notifies all [ScrollCanvas3DListener]s.
     */
    fun scrollTo(x: Int, y: Int) {
        val targetX = x.coerceIn(0, maxScrollX)
        val targetY = y.coerceIn(0, maxScrollY)
        val changed = targetX != scrollX || targetY != scrollY
        scrollXState = targetX
        scrollYState = targetY
        syncScrollBarRangesAndValues()
        activeScrollNative()?.let { impl ->
            val sx = scrollX
            val sy = scrollY
            GenericUiThreading.runOnUi {
                impl.setScrollPosition(sx, sy)
            }
        }
        if (changed) {
            dispatchScrollChanged()
        }
    }

    /**
     * Scrolls the simulated viewport by `(dx, dy)` pixels relative to the current `(scrollX, scrollY)`.
     */
    fun scrollBy(dx: Int, dy: Int) {
        scrollTo(scrollX + dx, scrollY + dy)
    }

    /**
     * Handles a mouse wheel or trackpad scroll gesture on the 3D canvas, updating `scrollX` / `scrollY`
     * and synchronizing the right and bottom scrollbars.
     */
    fun handleWheelEvent(event: WheelEvent) {
        val dx = if (event.shiftKey && event.deltaX == 0f) {
            event.deltaY.roundToInt()
        } else {
            event.deltaX.roundToInt()
        }
        val dy = if (event.shiftKey && event.deltaX == 0f) {
            0
        } else {
            event.deltaY.roundToInt()
        }
        if (dx != 0 || dy != 0) {
            scrollBy(dx, dy)
        }
    }

    /**
     * Registers a [ScrollCanvas3DListener] invoked whenever `scrollX`, `scrollY`, viewport size,
     * or content size changes so the application can re-render the viewport 3D canvas.
     */
    fun onScroll(listener: ScrollCanvas3DListener) {
        addScrollListener(listener)
    }

    fun addScrollListener(listener: ScrollCanvas3DListener) {
        if (listener !in scrollListeners) {
            scrollListeners.add(listener)
        }
    }

    fun removeScrollListener(listener: ScrollCanvas3DListener) {
        scrollListeners.remove(listener)
    }

    /**
     * Resolves the active [GpuRenderContext] ([VKContext] or [GLContext]) for the viewport-sized 3D canvas.
     */
    fun resolveRenderingContext(): GpuRenderContext? =
        (activeScrollNative()?.getRenderingContext() as? GpuRenderContext)
            ?: viewportCanvas.resolveRenderingContext()

    /**
     * Resolves the OpenGL ES [GLContext] for the viewport-sized 3D canvas when [backend] is [GpuBackendType.OPENGL_ES].
     */
    fun resolveGLContext(): GLContext? =
        resolveRenderingContext() as? GLContext

    /**
     * Resolves the Vulkan [VKContext] for the viewport-sized 3D canvas when [backend] is [GpuBackendType.VULKAN].
     */
    fun resolveVKContext(): VKContext? =
        resolveRenderingContext() as? VKContext

    /**
     * Registers a VBlank-synchronized render callback on [viewportCanvas].
     */
    fun registerVBlankRender(callback: VBlankRenderCallback<GpuRenderContext>): VBlankSubscription =
        viewportCanvas.registerVBlankRender(callback)

    /**
     * Requests a single on-demand render frame on the active viewport 3D canvas.
     */
    fun requestRender() {
        viewportCanvas.requestRender()
    }

    /**
     * Binds a [ScrollCanvas3DNativeImpl] peer directly (used by `:web` or tests) and synchronizes
     * viewport size, scrollable content size, scroll position, and scroll listener callbacks.
     */
    internal fun attachScrollNativeImpl(impl: ScrollCanvas3DNativeImpl<*, *>) {
        explicitScrollNative = impl
        configureScrollNativeImpl(impl)
    }

    private fun activeScrollNative(): ScrollCanvas3DNativeImpl<*, *>? =
        explicitScrollNative ?: typedNative<ScrollCanvas3DNativeImpl<*, *>>()

    private fun configureScrollNativeImpl(impl: ScrollCanvas3DNativeImpl<*, *>) {
        impl.setViewportSize(currentViewportWidth, currentViewportHeight)
        impl.setScrollableContentSize(currentContentWidth, currentContentHeight)
        impl.setScrollPosition(scrollX, scrollY)
        impl.setOnScrollListener { newScrollX, newScrollY ->
            val clampedX = newScrollX.coerceIn(0, maxScrollX)
            val clampedY = newScrollY.coerceIn(0, maxScrollY)
            if (clampedX != scrollX || clampedY != scrollY) {
                scrollXState = clampedX
                scrollYState = clampedY
                syncScrollBarRangesAndValues()
                dispatchScrollChanged()
            }
        }
    }

    private fun syncScrollBarRangesAndValues() {
        isSyncingScrollBars = true
        try {
            val maxX = maxScrollX.toDouble()
            val maxY = maxScrollY.toDouble()
            bottomScrollBar.max = maxX
            bottomScrollBar.upperValue = maxX
            bottomScrollBar.value = scrollX.toDouble().coerceIn(0.0, maxX)
            bottomScrollBar.isEnabled = maxScrollX > 0

            rightScrollBar.max = maxY
            rightScrollBar.upperValue = maxY
            rightScrollBar.value = scrollY.toDouble().coerceIn(0.0, maxY)
            rightScrollBar.isEnabled = maxScrollY > 0
        } finally {
            isSyncingScrollBars = false
        }
    }

    private fun dispatchScrollChanged() {
        val snapshot = scrollListeners.toList()
        for (listener in snapshot) {
            listener.onScrollChanged(
                scrollX = scrollX,
                scrollY = scrollY,
                viewportWidth = currentViewportWidth,
                viewportHeight = currentViewportHeight,
                contentWidth = currentContentWidth,
                contentHeight = currentContentHeight
            )
        }
    }

    protected override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
        factory.createExtensionNativeImpl(this)
            ?: Canvas3DExtension.createScrollCanvas3DNativeOrNull(
                viewportWidth = currentViewportWidth,
                viewportHeight = currentViewportHeight,
                contentWidth = currentContentWidth,
                contentHeight = currentContentHeight,
                backend = backend
            ) ?: factory.createContainer(componentClassPrefix, htmlTag)

    override fun syncStateToNative() {
        super.syncStateToNative()
        val impl = activeScrollNative() ?: return
        configureScrollNativeImpl(impl)
    }
}
