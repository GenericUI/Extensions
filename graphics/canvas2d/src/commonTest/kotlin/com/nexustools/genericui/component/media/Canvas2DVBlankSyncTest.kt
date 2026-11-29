package com.nexustools.genericui.component.media

import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas2DVBlankSyncSuite: JestSuiteNode = jestSuite("Canvas2DVBlankSyncTest") {

    it("testCanvas2DPresentsAtEndOfCurrentVBlankWhenDirtiedInsideVBlankAndOnNextVBlankWhenOutside") {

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
}
