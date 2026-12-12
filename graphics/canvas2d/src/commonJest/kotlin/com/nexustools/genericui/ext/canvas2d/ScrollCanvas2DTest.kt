package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val scrollCanvas2DSuite: JestSuiteNode = jestSuite("ScrollCanvas2DTest") {

    it("testViewportOnlyCanvasAndSystemScrollbarsSimulateScrolling", timeoutMs = 15_000L) {

        val scrollCanvas = ScrollCanvas2D(
            viewportWidth = 400,
            viewportHeight = 300,
            contentWidth = 2400,
            contentHeight = 1800
        )

        // The physical framebuffer is strictly viewport-sized (400x300), NOT 2400x1800!
        expect(scrollCanvas.viewportWidth).toEqual(400)
        expect(scrollCanvas.viewportHeight).toEqual(300)
        expect(scrollCanvas.contentWidth).toEqual(2400)
        expect(scrollCanvas.contentHeight).toEqual(1800)
        expect(scrollCanvas.imageBuffer.width).toEqual(400)
        expect(scrollCanvas.imageBuffer.height).toEqual(300)
        expect(scrollCanvas.maxScrollX).toEqual(2000)
        expect(scrollCanvas.maxScrollY).toEqual(1500)

        // On System targets, ScrollCanvas2D contains the viewportCanvas + right & bottom scrollbar components
        expect(scrollCanvas.children.size).toEqual(3)
        expect(scrollCanvas.children[0] === scrollCanvas.viewportCanvas).toBe(true)
        expect(scrollCanvas.children[1] === scrollCanvas.rightScrollBar).toBe(true)
        expect(scrollCanvas.children[2] === scrollCanvas.bottomScrollBar).toBe(true)
        expect(scrollCanvas.rightScrollBar.hasClass("scroll-canvas-scrollbar-right")).toBe(true)
        expect(scrollCanvas.bottomScrollBar.hasClass("scroll-canvas-scrollbar-bottom")).toBe(true)
        expect(scrollCanvas.rightScrollBar.max).toEqual(1500.0)
        expect(scrollCanvas.bottomScrollBar.max).toEqual(2000.0)

        var lastNotifiedX = -1
        var lastNotifiedY = -1
        var renderPassCount = 0
        scrollCanvas.onScroll { sx, sy, vw, vh, cw, ch ->
            lastNotifiedX = sx
            lastNotifiedY = sy
            expect(vw).toEqual(400)
            expect(vh).toEqual(300)
            expect(cw).toEqual(2400)
            expect(ch).toEqual(1800)

            // Re-render viewport canvas for simulated scroll offset
            val ctx = scrollCanvas.getContext()
            ctx.setFillColor(RgbaColor(32, 64, 128, 255))
            ctx.fillRect(0f, 0f, vw.toFloat(), vh.toFloat())
            renderPassCount++
        }

        // Scroll via scrollTo -> updates scrollbars and fires listener
        scrollCanvas.scrollTo(320, 480)
        expect(scrollCanvas.scrollX).toEqual(320)
        expect(scrollCanvas.scrollY).toEqual(480)
        expect(lastNotifiedX).toEqual(320)
        expect(lastNotifiedY).toEqual(480)
        expect(scrollCanvas.bottomScrollBar.value).toEqual(320.0)
        expect(scrollCanvas.rightScrollBar.value).toEqual(480.0)
        expect(renderPassCount).toEqual(1)

        // Move right scrollbar -> updates scrollY and fires listener
        scrollCanvas.rightScrollBar.onValueChanged?.invoke(900.0)
        expect(scrollCanvas.scrollX).toEqual(320)
        expect(scrollCanvas.scrollY).toEqual(900)
        expect(lastNotifiedY).toEqual(900)
        expect(renderPassCount).toEqual(2)

        // Move bottom scrollbar -> updates scrollX and fires listener
        scrollCanvas.bottomScrollBar.onValueChanged?.invoke(1150.0)
        expect(scrollCanvas.scrollX).toEqual(1150)
        expect(scrollCanvas.scrollY).toEqual(900)
        expect(lastNotifiedX).toEqual(1150)
        expect(renderPassCount).toEqual(3)

        // Wheel event on canvas -> adjusts scrollX / scrollY and synchronizes scrollbars
        scrollCanvas.handleWheelEvent(WheelEvent(x = 100f, y = 100f, deltaX = 50f, deltaY = 120f))
        expect(scrollCanvas.scrollX).toEqual(1200)
        expect(scrollCanvas.scrollY).toEqual(1020)
        expect(scrollCanvas.bottomScrollBar.value).toEqual(1200.0)
        expect(scrollCanvas.rightScrollBar.value).toEqual(1020.0)
        expect(renderPassCount).toEqual(4)

        // Clamping beyond bounds
        scrollCanvas.scrollTo(99999, 99999)
        expect(scrollCanvas.scrollX).toEqual(2000)
        expect(scrollCanvas.scrollY).toEqual(1500)
        expect(scrollCanvas.imageBuffer.width).toEqual(400)
        expect(scrollCanvas.imageBuffer.height).toEqual(300)

    }


    it("testCanvas2DAndScrollCanvas2DViewportAndIntrinsicProviders", timeoutMs = 15_000L) {

        val surface = Canvas2D(width = 640, height = 360)
        val surfaceViewport: ViewportSurfaceProvider = surface
        val surfaceIntrinsic: IntrinsicSizeProvider = surface
        expect(surfaceViewport.viewportExcludesScrollbars).toBe(false)
        expect(surfaceViewport.viewportWidth).toEqual(640)
        expect(surfaceViewport.viewportHeight).toEqual(360)
        expect(surfaceIntrinsic.intrinsicWidth).toEqual(640)
        expect(surfaceIntrinsic.intrinsicHeight).toEqual(360)

        val surfaceResizes = mutableListOf<Pair<Int, Int>>()
        val surfaceSub = surfaceViewport.addViewportSizeListener { w, h -> surfaceResizes.add(w to h) }
        surface.syncSurfaceSize(512, 256)
        expect(surfaceViewport.viewportWidth).toEqual(512)
        expect(surfaceViewport.viewportHeight).toEqual(256)
        expect(surfaceResizes).toEqual(listOf(512 to 256))
        surfaceSub.dispose()

        val scrollCanvas = ScrollCanvas2D(
            viewportWidth = 500,
            viewportHeight = 350,
            contentWidth = 2000,
            contentHeight = 1400
        )
        val scrollViewport: ViewportSurfaceProvider = scrollCanvas
        val scrollIntrinsic: IntrinsicSizeProvider = scrollCanvas
        val scrollFrameTarget: FramePresentTarget = scrollCanvas
        expect(scrollViewport.viewportExcludesScrollbars).toBe(true)
        expect(scrollViewport.viewportWidth).toEqual(500)
        expect(scrollViewport.viewportHeight).toEqual(350)
        expect(scrollIntrinsic.intrinsicWidth).toEqual(500)
        expect(scrollIntrinsic.intrinsicHeight).toEqual(350)

        var presentedCallbacks = 0
        val beforePresentListener: (Long, Double) -> Unit = { _, _ -> presentedCallbacks++ }
        scrollFrameTarget.addBeforeFramePresentListener(beforePresentListener)
        scrollCanvas.viewportCanvas.swapBuffers()
        expect(presentedCallbacks).toEqual(1)
        expect(scrollFrameTarget.presentedFrameCount).toEqual(1L)
        scrollFrameTarget.removeBeforeFramePresentListener(beforePresentListener)

        val scrollResizes = mutableListOf<Pair<Int, Int>>()
        val scrollSub = scrollViewport.addViewportSizeListener { w, h -> scrollResizes.add(w to h) }
        scrollCanvas.setViewportSize(720, 480)
        expect(scrollViewport.viewportWidth).toEqual(720)
        expect(scrollViewport.viewportHeight).toEqual(480)
        expect(scrollIntrinsic.intrinsicWidth).toEqual(720)
        expect(scrollIntrinsic.intrinsicHeight).toEqual(480)
        expect(scrollResizes).toEqual(listOf(720 to 480))

        scrollCanvas.setContentSize(2500, 1800)
        scrollCanvas.scrollTo(100, 120)
        scrollCanvas.scrollBy(25, 30)
        expect(scrollCanvas.scrollX).toEqual(125)
        expect(scrollCanvas.scrollY).toEqual(150)
        scrollSub.dispose()
        scrollCanvas.setViewportSize(640, 360)
        expect(scrollResizes.size).toEqual(1)
        scrollCanvas.dispose()
    }

    it("testSystemScrollCanvas2DNativeImplAttributesStylesListenersAndDispose", timeoutMs = 15_000L) {
        val native = SystemScrollCanvas2DNativeImpl(
            initialViewportWidth = 160,
            initialViewportHeight = 120,
            initialContentWidth = 640,
            initialContentHeight = 480
        )
        expect(native.isWebScrollContainer).toBe(false)
        expect(native.getBounds()).toEqual(Rect(0, 0, 160, 120))
        expect(native.getDevicePixelRatio()).toEqual(1.0f)

        native.setClass("scroll-2d")
        native.addClass("active")
        expect(native.hasClass("active")).toBe(true)
        native.removeClass("active")
        expect(native.hasClass("active")).toBe(false)

        native.setAttribute("data-canvas", "doc")
        expect(native.getAttribute("data-canvas")).toEqual("doc")
        expect(native.getAttributesSnapshot().size).toEqual(1)
        native.setAttribute("data-canvas", null)
        expect(native.getAttribute("data-canvas")).toBeNull()

        native.applyComputedStyle(
            ComputedStyle(
                opacity = 0.5f,
                visibility = CssVisibility.HIDDEN,
                pointerEvents = CssPointerEvents.NONE,
                width = CssLength.px(200),
                height = CssLength.px(150)
            )
        )
        expect(native.getOpacity()).toEqual(0.5f)
        expect(native.isVisible()).toBe(false)
        expect(native.isPointerEventsPassThrough()).toBe(true)
        expect(native.getSurfaceWidth()).toEqual(200)
        expect(native.getSurfaceHeight()).toEqual(150)
        expect(native.getPreferredSize()).toEqual(Size(200, 150))

        var clicks = 0
        var dblClicks = 0
        var ctxMenus = 0
        var downs = 0
        var moves = 0
        var ups = 0
        var enters = 0
        var leaves = 0
        var wheels = 0
        var keyDowns = 0
        var keyUps = 0
        native.setOnClick { clicks++ }
        native.setOnDoubleClick { dblClicks++ }
        native.setOnContextMenu { ctxMenus++ }
        native.setOnPointerDown { downs++ }
        native.setOnPointerMove { moves++ }
        native.setOnPointerUp { ups++ }
        native.setOnPointerEnter { enters++ }
        native.setOnPointerLeave { leaves++ }
        native.setOnWheel { wheels++ }
        native.setOnKeyDown { keyDowns++ }
        native.setOnKeyUp { keyUps++ }

        expect(native.dispatchPointerDown(PointerEvent(x = 1f, y = 2f))).toBe(false)
        expect(native.dispatchKeyDown(KeyEvent(key = "Enter"))).toBe(true)
        expect(keyDowns).toEqual(1)

        native.applyComputedStyle(
            ComputedStyle(
                visibility = CssVisibility.VISIBLE,
                display = CssDisplay.BLOCK,
                pointerEvents = CssPointerEvents.AUTO
            )
        )
        expect(native.isVisible()).toBe(true)
        expect(native.isPointerEventsPassThrough()).toBe(false)

        expect(native.dispatchClick()).toBe(true)
        expect(native.dispatchDoubleClick()).toBe(true)
        expect(native.dispatchContextMenu(PointerEvent(x = 3f, y = 4f))).toBe(true)
        expect(native.dispatchPointerDown(PointerEvent(x = 3f, y = 4f))).toBe(true)
        expect(native.dispatchPointerMove(PointerEvent(x = 5f, y = 6f))).toBe(true)
        expect(native.dispatchPointerUp(PointerEvent(x = 5f, y = 6f))).toBe(true)
        expect(native.dispatchPointerEnter(PointerEvent(x = 5f, y = 6f))).toBe(true)
        expect(native.dispatchPointerLeave(PointerEvent(x = 5f, y = 6f))).toBe(true)
        expect(native.dispatchWheel(WheelEvent(x = 2f, y = 2f, deltaX = 0f, deltaY = 24f))).toBe(true)
        expect(native.dispatchKeyUp(KeyEvent(key = "Enter"))).toBe(true)

        expect(clicks).toEqual(1)
        expect(dblClicks).toEqual(1)
        expect(ctxMenus).toEqual(1)
        expect(downs).toEqual(1)
        expect(moves).toEqual(1)
        expect(ups).toEqual(1)
        expect(enters).toEqual(1)
        expect(leaves).toEqual(1)
        expect(wheels).toEqual(1)
        expect(keyUps).toEqual(1)

        native.setEnabled(false)
        expect(native.dispatchClick()).toBe(false)
        expect(native.dispatchKeyUp(KeyEvent(key = "Enter"))).toBe(false)
        native.setEnabled(true)

        val ctx = native.getRenderingContext()
        ctx.setFillColor(RgbaColor(200, 100, 50, 255))
        ctx.fillRect(0f, 0f, 200f, 150f)
        expect(native.captureFrameToRgba().size).toEqual(200 * 150 * 4)
        expect(native.captureFrameToJpeg(80).size > 4).toBe(true)

        var vblankCalls = 0
        native.setVBlankLoopActive(true) { vblankCalls++ }
        native.requestSingleRender()
        expect(vblankCalls).toEqual(1)

        native.dispose()
        expect(native.isDisposed).toBe(true)
        expect(native.dispatchClick()).toBe(false)
        expect(native.dispatchKeyDown(KeyEvent(key = "Esc"))).toBe(false)
        native.requestSingleRender()
        expect(vblankCalls).toEqual(1)
        native.dispose()
    }
}
