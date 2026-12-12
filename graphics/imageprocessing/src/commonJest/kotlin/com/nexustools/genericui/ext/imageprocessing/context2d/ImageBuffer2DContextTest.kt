package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val imageBuffer2DContextSuite: JestSuiteNode = jestSuite("ImageBuffer2DContextTest") {

    it("testImageBuffer2DContextFullHtml5ParityAndDirtyTracking") {

        val buffer = DefaultCpuImageBuffer(width = 160, height = 120, doubleBuffer = true)
        var dirtyNotificationCount = 0
        buffer.addDirtyListener { _, _, _, _, _ ->
            dirtyNotificationCount++
        }

        val ctx: ImageBuffer2DContext = buffer.getContext()
        expect(ctx.width).toEqual(160)
        expect(ctx.height).toEqual(120)

        // 1. State stack & 2D affine matrix transforms
        ctx.save()
        ctx.translate(10f, 15f)
        ctx.scale(2f, 2f)
        val matrix = ctx.getTransform()
        expect(matrix.a).toEqual(2f)
        expect(matrix.d).toEqual(2f)
        expect(matrix.e).toEqual(10f)
        expect(matrix.f).toEqual(15f)
        ctx.restore()
        expect(ctx.getTransform().isIdentity).toBe(true)

        // 2. Gradients (Linear, Radial, Conic) & Patterns
        val linear = ctx.createLinearGradient(0f, 0f, 100f, 0f).apply {
            addColorStop(0f, RgbaColor(255, 0, 0, 255))
            addColorStop(1f, RgbaColor(0, 0, 255, 255))
        }
        ctx.setFillGradient(linear)
        ctx.fillRect(0f, 0f, 100f, 20f)
        expect(buffer.isDirty).toBe(true)
        expect(dirtyNotificationCount > 0).toBe(true)

        val conic = ctx.createConicGradient(0f, 50f, 50f).apply {
            addColorStop(0f, RgbaColor.RED)
            addColorStop(0.5f, RgbaColor.GREEN)
            addColorStop(1f, RgbaColor.RED)
        }
        expect(conic.sampleAt(80f, 50f).r).toEqual(RgbaColor.RED.r)

        // 3. ImageBufferPath2D & hit testing (isPointInPath, isPointInStroke) + scanline fill
        val path = ImageBufferPath2D().apply {
            roundRect(20f, 30f, 60f, 40f, 8f)
        }
        expect(ctx.isPointInPath(path, 50f, 50f, ImageBufferFillRule.NONZERO)).toBe(true)
        expect(ctx.isPointInPath(path, 5f, 5f, ImageBufferFillRule.NONZERO)).toBe(false)
        ctx.lineWidth = 4f
        expect(ctx.isPointInStroke(path, 20f, 50f)).toBe(true)
        ctx.setFillColor(RgbaColor(0, 200, 100, 255))
        ctx.fill(path)
        expect(buffer.getPixel(50, 50).g).toEqual(200)

        // 4. ScalableVectorFontEngine & ImageBufferTextMetrics
        ctx.setFont(
            fontFamily = "sans-serif",
            fontSizePx = 24f,
            fontWeight = 700,
            fontStyle = ImageBufferFontStyle.ITALIC,
            fontStretch = ImageBufferFontStretch.EXPANDED,
            fontVariantCaps = ImageBufferFontVariantCaps.SMALL_CAPS
        )
        val metrics = ctx.measureText("GenericUI 2D")
        expect(metrics.width > 40f).toBe(true)
        expect(metrics.fontBoundingBoxAscent > 0f).toBe(true)
        expect(metrics.fontBoundingBoxDescent > 0f).toBe(true)

        ctx.setFillColor(RgbaColor.WHITE)
        ctx.fillText("GenericUI", 12f, 90f)

        // 5. All 26 Porter-Duff & W3C composite operations
        expect(ImageBufferCompositeOperation.entries.size).toEqual(26)
        for (op in ImageBufferCompositeOperation.entries) {
            val blended = op.blend(RgbaColor(200, 100, 50, 180), RgbaColor(40, 120, 220, 200))
            expect(blended.r in 0..255).toBe(true)
            expect(blended.g in 0..255).toBe(true)
            expect(blended.b in 0..255).toBe(true)
            expect(blended.a in 0..255).toBe(true)
        }

        // 6. Double-buffer flush clears dirty state
        buffer.swapBuffers()
        expect(buffer.isDirty).toBe(false)
        expect(buffer.swapCount).toEqual(1L)

    }
}
