package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val scrollCanvas2DSuite: JestSuiteNode = jestSuite("ScrollCanvas2DTest") {

    it("testViewportOnlyCanvasAndSystemScrollbarsSimulateScrolling") {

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


    it("testCanvas2DAndScrollCanvas2DOverlayHostsExcludeScrollbarsAndHaveNoDefaultOverlay") {

        val surface = Canvas2D(width = 640, height = 360)
        val surfaceHost = surface.withOverlay()
        expect(surfaceHost.activeOverlay).toBeNull()
        expect(surfaceHost.canvas === surface).toBe(true)
        expect(surfaceHost.overlayRoot.style.width).toEqual(CssLength.px(640))
        expect(surfaceHost.overlayRoot.style.height).toEqual(CssLength.px(360))

        val customOverlay = object : AbstractOverlay("test-2d-overlay") {}
        val attachedSurfaceHost = surface.attachOverlay(customOverlay)
        expect(attachedSurfaceHost.activeOverlay === customOverlay).toBe(true)
        expect(customOverlay.style.width).toEqual(CssLength.px(640))
        expect(customOverlay.style.height).toEqual(CssLength.px(360))

        val scrollCanvas = ScrollCanvas2D(
            viewportWidth = 500,
            viewportHeight = 350,
            contentWidth = 2000,
            contentHeight = 1400
        )
        val scrollHost = scrollCanvas.withOverlay()
        expect(scrollHost.activeOverlay).toBeNull()
        expect(scrollHost.overlayCoversScrollbars).toBe(false)
        expect(scrollHost.overlayRoot.style.width).toEqual(CssLength.px(500))
        expect(scrollHost.overlayRoot.style.height).toEqual(CssLength.px(350))
        expect(scrollHost.overlayRoot.getAttribute("data-excludes-scrollbars")).toEqual("true")

        val scrollOverlay = object : AbstractOverlay("scroll-2d-overlay") {}
        scrollHost.attachOverlay(scrollOverlay)
        expect(scrollHost.activeOverlay === scrollOverlay).toBe(true)
        expect(scrollOverlay.style.width).toEqual(CssLength.px(500))
        expect(scrollOverlay.style.height).toEqual(CssLength.px(350))

        scrollCanvas.setViewportSize(720, 480)
        expect(scrollHost.overlayRoot.style.width).toEqual(CssLength.px(720))
        expect(scrollHost.overlayRoot.style.height).toEqual(CssLength.px(480))
        expect(scrollOverlay.style.width).toEqual(CssLength.px(720))
        expect(scrollOverlay.style.height).toEqual(CssLength.px(480))

    }
}
