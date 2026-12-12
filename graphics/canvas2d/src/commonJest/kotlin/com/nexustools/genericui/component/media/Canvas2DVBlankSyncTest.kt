package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.ext.canvas2d.Canvas2DExtension
import com.nexustools.genericui.ext.canvas2d.ScrollCanvas2D
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas2DVBlankSyncSuite: JestSuiteNode = jestSuite("Canvas2DVBlankSyncTest") {

    it("testCanvas2DPresentsAtEndOfCurrentVBlankWhenDirtiedInsideVBlankAndOnNextVBlankWhenOutside", timeoutMs = 15_000L) {

        VBlankWatcher.reset()

        val canvas = Canvas2D(width = 200, height = 150, doubleBuffer = true)
        val ctx: ImageBuffer2DContext = canvas.getContext()
        expect(canvas.imageBuffer.doubleBuffer).toBe(true)
        expect(canvas.presentedFrameCount).toEqual(0L)

        // Case 1: Dirtied OUTSIDE a VBlank callback -> scheduled for next VBlank tick
        expect(VBlankWatcher.isInVBlankCallback).toBe(false)
        ctx.setFillColor(RgbaColor(255, 64, 32, 255))
        ctx.fillRect(10f, 10f, 50f, 50f)

        // Before the next VBlank tick fires, the surface has not yet swapped
        expect(canvas.presentedFrameCount).toEqual(0L)

        // Step the global VBlank watcher -> surface swaps on this VBlank tick
        VBlankWatcher.stepFrame(16.67)
        expect(canvas.presentedFrameCount).toEqual(1L)
        expect(canvas.imageBuffer.isDirty).toBe(false)

        // Case 2: Dirtied INSIDE a Canvas2D VBlank render callback -> presents immediately at end of callback
        var inCallbackVerified = false
        var presentedBeforeCallbackReturn = 0L
        canvas.registerVBlankRender { renderCtx, _, _, _ ->
            inCallbackVerified = VBlankWatcher.isInVBlankCallback
            renderCtx.setFillColor(RgbaColor(32, 180, 255, 255))
            renderCtx.fillRect(20f, 20f, 80f, 40f)
            presentedBeforeCallbackReturn = canvas.presentedFrameCount
        }

        canvas.dispatchVBlankFrame(33.34)
        expect(inCallbackVerified).toBe(true)
        // Was 1L during the callback body, and immediately became 2L at the end of that VBlank callback
        expect(presentedBeforeCallbackReturn).toEqual(1L)
        expect(canvas.presentedFrameCount).toEqual(2L)
        expect(canvas.imageBuffer.isDirty).toBe(false)

    }

    it("exercisesCanvas2DHelpersExtensionApiAndViewportProviders", timeoutMs = 15_000L) {
        val sheet = Canvas2DExtension.ensureStyleSheetRegistered()
        expect(sheet === Canvas2DExtension.defaultStyleSheet()).toBe(true)

        val ctx = Canvas2DExtension.createContext(width = 64, height = 48, doubleBuffer = false)
        ctx.setFillColor(RgbaColor(10, 200, 30, 255))
        ctx.fillRect(0f, 0f, 64f, 48f)
        val fullExtracted = Canvas2DExtension.extractImageBuffer(ctx)
        expect(fullExtracted.width).toEqual(64)
        expect(fullExtracted.height).toEqual(48)
        val subExtracted = Canvas2DExtension.extractImageBuffer(ctx, x = 4, y = 4, width = 16, height = 12)
        expect(subExtracted.width).toEqual(16)
        expect(subExtracted.height).toEqual(12)

        val canvas = Canvas2D(width = 80, height = 60, doubleBuffer = true, initialAntialias = true)
        expect(canvas.hasNativeRenderingContext()).toBe(false)
        canvas.antialias = false
        expect(canvas.antialias).toBe(false)
        val stamp = ImageBuffer(8, 8, PixelFormat.RGBA_8888, bytes = ByteArray(8 * 8 * 4) { -1 })
        canvas.drawImage(stamp, 2f, 2f)
        val copied = canvas.toImageBuffer()
        expect(copied.width).toEqual(80)
        expect(copied.getPixel(4, 4).r).toEqual(255)

        var presentedEvents = 0
        val listener: (Long, Double) -> Unit = { _, _ -> presentedEvents++ }
        canvas.addBeforeFramePresentListener(listener)
        canvas.swapBuffers()
        expect(presentedEvents).toEqual(1)
        canvas.removeBeforeFramePresentListener(listener)
        canvas.swapBuffers()
        expect(presentedEvents).toEqual(1)

        val viewportEvents = mutableListOf<Pair<Int, Int>>()
        val provider: ViewportSurfaceProvider = canvas
        val intrinsic: IntrinsicSizeProvider = canvas
        expect(provider.viewportExcludesScrollbars).toBe(false)
        expect(intrinsic.intrinsicWidth).toEqual(80)
        expect(intrinsic.intrinsicHeight).toEqual(60)
        val viewportReg = provider.addViewportSizeListener { w, h -> viewportEvents.add(w to h) }
        canvas.syncSurfaceSize(96, 72)
        expect(provider.viewportWidth).toEqual(96)
        expect(provider.viewportHeight).toEqual(72)
        expect(intrinsic.intrinsicWidth).toEqual(96)
        expect(intrinsic.intrinsicHeight).toEqual(72)
        expect(viewportEvents).toEqual(listOf(96 to 72))
        viewportReg.dispose()
        canvas.syncSurfaceSize(120, 90)
        expect(viewportEvents.size).toEqual(1)

        val scrollCanvas = ScrollCanvas2D(viewportWidth = 100, viewportHeight = 80, contentWidth = 300, contentHeight = 250)
        val scrollProvider: ViewportSurfaceProvider = scrollCanvas
        val scrollIntrinsic: IntrinsicSizeProvider = scrollCanvas
        expect(scrollProvider.viewportExcludesScrollbars).toBe(true)
        expect(scrollIntrinsic.intrinsicWidth).toEqual(100)
        expect(scrollIntrinsic.intrinsicHeight).toEqual(80)
        scrollCanvas.setContentSize(360, 300)
        scrollCanvas.setViewportSize(110, 90)
        expect(scrollProvider.viewportWidth).toEqual(110)
        expect(scrollProvider.viewportHeight).toEqual(90)
        scrollCanvas.scrollTo(12, 18)
        scrollCanvas.scrollBy(3, 2)
        expect(scrollCanvas.scrollX).toEqual(15)
        expect(scrollCanvas.scrollY).toEqual(20)
        scrollCanvas.dispose()
    }
}
