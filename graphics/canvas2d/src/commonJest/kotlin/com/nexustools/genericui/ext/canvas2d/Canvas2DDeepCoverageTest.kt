package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.media.CurveEditor
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.geometry.Point
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas2DDeepCoverageSuite: JestSuiteNode = jestSuite("Canvas2DDeepCoverageTest") {

    beforeEach {
        VBlankWatcher.reset()
    }

    afterEach {
        VBlankWatcher.reset()
    }

    it("covers ScrollCanvas2D properties, wheel shift-horizontal scroll, drawImage/toImageBuffer, and native attachment", timeoutMs = 15_000L) {
        val sc = ScrollCanvas2D(
            viewportWidth = 120,
            viewportHeight = 80,
            contentWidth = 400,
            contentHeight = 300,
            doubleBuffer = true,
            initialAntialias = true
        )
        expect(sc.surfaceWidth).toEqual(120)
        expect(sc.surfaceHeight).toEqual(80)
        expect(sc.antialias).toBe(true)
        sc.antialias = false
        expect(sc.antialias).toBe(false)

        var scrollNotifs = 0
        val listener = ScrollCanvas2DListener { _, _, _, _, _, _ -> scrollNotifs++ }
        sc.addScrollListener(listener)
        sc.addScrollListener(listener) // deduplicates

        // Property setters for viewportWidth/viewportHeight/contentWidth/contentHeight
        sc.viewportWidth = 140
        sc.viewportHeight = 90
        sc.contentWidth = 500
        sc.contentHeight = 400
        expect(sc.viewportWidth).toEqual(140)
        expect(sc.viewportHeight).toEqual(90)
        expect(sc.contentWidth).toEqual(500)
        expect(sc.contentHeight).toEqual(400)

        // Shift+wheel with deltaX == 0 maps deltaY into horizontal scrollX
        sc.handleWheelEvent(WheelEvent(x = 10f, y = 10f, deltaX = 0f, deltaY = 45f, shiftKey = true))
        expect(sc.scrollX).toEqual(45)
        expect(sc.scrollY).toEqual(0)

        // Zero wheel delta is a no-op
        sc.handleWheelEvent(WheelEvent(x = 10f, y = 10f, deltaX = 0f, deltaY = 0f))
        expect(sc.scrollX).toEqual(45)

        // VBlank & buffer operations
        var vblankRuns = 0
        val sub = sc.registerVBlankRender { ctx, _, _, _ ->
            vblankRuns++
            ctx.setFillColor(RgbaColor(12, 34, 56, 255))
            ctx.fillRect(0f, 0f, 10f, 10f)
        }
        sc.dispatchVBlankFrame(16.0)
        expect(vblankRuns).toEqual(1)
        sc.requestRender()
        sc.swapBuffers()
        sub.dispose()

        val stamp = ImageBuffer(8, 8, PixelFormat.RGBA_8888, bytes = ByteArray(8 * 8 * 4) { (-1).toByte() })
        sc.drawImage(stamp, 2f, 2f)
        val snap = sc.toImageBuffer()
        expect(snap.width).toEqual(140)
        expect(snap.height).toEqual(90)

        // Attach SystemScrollCanvas2DNativeImpl and verify native scroll listener & getters
        val nativeImpl = SystemScrollCanvas2DNativeImpl(140, 90, 500, 400)
        sc.attachScrollNativeImpl(nativeImpl)
        nativeImpl.setScrollPosition(80, 60)
        expect(sc.scrollX).toEqual(80)
        expect(sc.scrollY).toEqual(60)
        expect(nativeImpl.getScrollX()).toEqual(80)
        expect(nativeImpl.getScrollY()).toEqual(60)
        expect(nativeImpl.getClass().isNotEmpty()).toBe(true)
        nativeImpl.setPointerEventsPassThrough(true)
        expect(nativeImpl.isPointerEventsPassThrough()).toBe(true)
        nativeImpl.setTooltipText("scroll-tip")
        expect(nativeImpl.getTooltipText()).toEqual("scroll-tip")
        nativeImpl.setVisible(false)
        expect(nativeImpl.isVisible()).toBe(false)
        nativeImpl.setEnabled(false)
        expect(nativeImpl.isEnabled()).toBe(false)
        expect(nativeImpl.getLastComputedStyle()).toBeNull()

        sc.removeScrollListener(listener)
        val prevNotifs = scrollNotifs
        sc.scrollTo(10, 10)
        expect(scrollNotifs).toEqual(prevNotifs)
        nativeImpl.dispose()
        sc.dispose()
    }

    it("covers Canvas2DExtension helpers, Canvas2D resize, CurveEditor defaults, and TextLayout edge paths", timeoutMs = 15_000L) {
        val rawBuf = Canvas2DExtension.createImageBuffer(width = 48, height = 32)
        val wrappedCtx = Canvas2DExtension.wrapImageBufferContext(rawBuf)
        expect(wrappedCtx.width).toEqual(48)
        rawBuf.dispose()

        val defaultCtx = Canvas2DExtension.createContext()
        expect(defaultCtx.width).toEqual(800)
        expect(defaultCtx.height).toEqual(600)
        defaultCtx.imageBuffer.dispose()

        val scrollNative = Canvas2DExtension.createScrollCanvas2DNative(viewportWidth = 100, viewportHeight = 80)
        expect(scrollNative.getSurfaceWidth()).toEqual(100)
        expect(scrollNative.getSurfaceHeight()).toEqual(80)
        scrollNative.dispose()

        val c2d = Canvas2D(width = 40, height = 30, doubleBuffer = true)
        val firstBuf = c2d.imageBuffer
        expect(firstBuf.width).toEqual(40)
        c2d.style.width = CssLength.px(64)
        c2d.style.height = CssLength.px(48)
        expect(c2d.imageBuffer.width).toEqual(64)
        expect(c2d.imageBuffer.height).toEqual(48)
        c2d.dispose()

        val curve = CurveEditor()
        curve.controlPoint1 = Point(0.2f, 0.1f)
        curve.controlPoint2 = Point(0.8f, 0.9f)
        val lut = curve.sampleLut()
        expect(lut.size).toEqual(256)
        curve.dispose()

        // CanvasTextLayoutHelper single oversized word & vertical overflow before paragraph break
        val textBuf = Canvas2DExtension.createImageBuffer(width = 60, height = 24)
        val textCtx = textBuf.getContext()
        val fitted = CanvasTextLayoutHelper.fillTextFitted(
            ctx = textCtx,
            text = "Title",
            bounds = Rect(0, 0, 100, 24),
            horizontalAlign = TextAlignment.START
        )
        expect(fitted > 0f).toBe(true)

        val overflow = CanvasTextLayoutHelper.fillTextAreaWithOverflow(
            ctx = textCtx,
            text = "Supercalifragilisticexpialidocious\nSecondLine\n\nFourthLine",
            bounds = Rect(0, 0, 50, 18),
            fontSizePx = 14f
        )
        expect(overflow.isNotEmpty()).toBe(true)
        textBuf.dispose()
    }
}
