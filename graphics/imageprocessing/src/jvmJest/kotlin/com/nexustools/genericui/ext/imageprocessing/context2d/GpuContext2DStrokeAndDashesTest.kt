package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gpuContext2DStrokeAndDashesSuite: JestSuiteNode = jestSuite("GpuContext2DStrokeAndDashesTest") {

    it("GpuAcceleratedContext2DBackend renders dashed strokes with lineDashOffset on paths and strokeRect") {
        val surface = SystemGpuImageBuffer(width = 160, height = 80, doubleBuffer = true)
        val ctx = surface.getContext()
        ctx.antialias = false
        ctx.setStrokeColor(RgbaColor(255, 80, 40, 255))
        ctx.lineWidth = 4f

        // Odd-length pattern [10] duplicates to [10, 10]; offset=2 shifts first dash to [0..8), gap [8..18), dash [18..28)
        ctx.setLineDash(floatArrayOf(10f), 2f)
        expect(ctx.getLineDash().toList()).toEqual(listOf(10f, 10f))
        expect(ctx.lineDashOffset).toEqual(2f)

        ctx.beginPath()
        ctx.moveTo(10f, 20f)
        ctx.lineTo(70f, 20f)
        ctx.stroke()

        // First dash covers x=[10..18)
        expect(surface.getPixel(13, 20).r).toEqual(255)
        // First gap covers x=[18..28)
        expect(surface.getPixel(22, 20).a).toEqual(0)
        // Second dash covers x=[28..38)
        expect(surface.getPixel(32, 20).r).toEqual(255)

        // Dashed strokeRect
        ctx.setLineDash(floatArrayOf(8f, 8f), 0f)
        ctx.strokeRect(10f, 40f, 60f, 24f)
        expect(surface.getPixel(14, 40).r).toEqual(255)
        expect(surface.getPixel(22, 40).a).toEqual(0)
        expect(surface.getPixel(30, 40).r).toEqual(255)

        // Zero-sum dash pattern falls back to solid stroke
        ctx.setLineDash(floatArrayOf(0f, 0f), 0f)
        ctx.beginPath()
        ctx.moveTo(80f, 20f)
        ctx.lineTo(140f, 20f)
        ctx.stroke()
        expect(surface.getPixel(100, 20).r).toEqual(255)
        expect(surface.getPixel(120, 20).r).toEqual(255)

        surface.dispose()
    }

    it("GpuAcceleratedContext2DBackend distinguishes BUTT, SQUARE, and ROUND line caps") {
        val surface = SystemGpuImageBuffer(width = 120, height = 90, doubleBuffer = true)
        val ctx = surface.getContext()
        ctx.antialias = false
        ctx.setStrokeColor(RgbaColor(0, 200, 255, 255))
        ctx.lineWidth = 10f // halfW = 5

        // BUTT at y=15, x=[20..60]: x=17 is outside cap
        ctx.lineCap = ImageBufferLineCap.BUTT
        ctx.beginPath()
        ctx.moveTo(20f, 15f)
        ctx.lineTo(60f, 15f)
        ctx.stroke()
        expect(surface.getPixel(25, 15).b).toEqual(255)
        expect(surface.getPixel(17, 15).a).toEqual(0)
        expect(surface.getPixel(62, 15).a).toEqual(0)

        // SQUARE at y=45, x=[20..60]: extends [15..65] x [40..50], including corners (16, 41)
        ctx.lineCap = ImageBufferLineCap.SQUARE
        ctx.beginPath()
        ctx.moveTo(20f, 45f)
        ctx.lineTo(60f, 45f)
        ctx.stroke()
        expect(surface.getPixel(17, 45).b).toEqual(255)
        expect(surface.getPixel(16, 41).b).toEqual(255)
        expect(surface.getPixel(63, 45).b).toEqual(255)

        // ROUND at y=75, x=[20..60]: extends on axis (17, 75) but NOT square corner (16, 71)
        // Distance from (20, 75) to (16.5, 71.5) is sqrt(3.5^2 + 3.5^2) = 4.95 <= 5; use (15.5, 70.5) => dist=6.36 > 5 vs SQUARE (15.5, 70.5) inside [15..65]x[70..80]? Wait: (16, 71) has center (16.5, 71.5); test (15, 70) -> center (15.5, 70.5) => dx=-4.5, dy=-4.5 => dist=6.36 > 5 (outside ROUND, inside SQUARE halfW=5!)
        ctx.lineCap = ImageBufferLineCap.ROUND
        ctx.beginPath()
        ctx.moveTo(20f, 75f)
        ctx.lineTo(60f, 75f)
        ctx.stroke()
        expect(surface.getPixel(17, 75).b).toEqual(255)
        expect(surface.getPixel(15, 70).a).toEqual(0)

        surface.dispose()
    }

    it("GpuAcceleratedContext2DBackend distinguishes MITER, BEVEL, ROUND joins and avoids double-blend") {
        val surface = SystemGpuImageBuffer(width = 180, height = 90, doubleBuffer = true)
        val ctx = surface.getContext()
        ctx.antialias = false
        ctx.setStrokeColor(RgbaColor(120, 240, 60, 255))
        ctx.lineWidth = 10f // halfW = 5

        // 1. MITER join at (30, 30): (10, 30) -> (30, 30) -> (30, 60)
        // Outer corner is top-right: (30 + 4, 30 - 4) = (34, 26) -> pixel center (34.5, 25.5) inside miter box [30..35]x[25..30]
        ctx.lineJoin = ImageBufferLineJoin.MITER
        ctx.miterLimit = 10f
        ctx.beginPath()
        ctx.moveTo(10f, 30f)
        ctx.lineTo(30f, 30f)
        ctx.lineTo(30f, 60f)
        ctx.stroke()
        expect(surface.getPixel(34, 25).g).toEqual(240)

        // 2. BEVEL join at (80, 30): (60, 30) -> (80, 30) -> (80, 60)
        // Outer bevel line connects (80, 25) to (85, 30), so (84, 25) (center 84.5, 25.5) is OUTSIDE bevel
        ctx.lineJoin = ImageBufferLineJoin.BEVEL
        ctx.beginPath()
        ctx.moveTo(60f, 30f)
        ctx.lineTo(80f, 30f)
        ctx.lineTo(80f, 60f)
        ctx.stroke()
        expect(surface.getPixel(81, 28).g).toEqual(240) // inside bevel triangle
        expect(surface.getPixel(84, 25).a).toEqual(0)   // outside bevel cut

        // 3. ROUND join at (130, 30): (110, 30) -> (130, 30) -> (130, 60)
        // Pixel (133, 26) has center (133.5, 26.5): dist from (130, 30) = sqrt(3.5^2 + 3.5^2) = 4.95 <= 5 (inside ROUND, outside BEVEL)
        ctx.lineJoin = ImageBufferLineJoin.ROUND
        ctx.beginPath()
        ctx.moveTo(110f, 30f)
        ctx.lineTo(130f, 30f)
        ctx.lineTo(130f, 60f)
        ctx.stroke()
        expect(surface.getPixel(133, 26).g).toEqual(240)
        expect(surface.getPixel(134, 25).a).toEqual(0)

        // 4. MITER limit fallback to BEVEL on sharp bend (miterRatio = sqrt(2) ~ 1.414 > 1.2)
        ctx.clearRect(0f, 0f, 180f, 90f)
        ctx.lineJoin = ImageBufferLineJoin.MITER
        ctx.miterLimit = 1.2f
        ctx.beginPath()
        ctx.moveTo(10f, 30f)
        ctx.lineTo(30f, 30f)
        ctx.lineTo(30f, 60f)
        ctx.stroke()
        expect(surface.getPixel(34, 25).a).toEqual(0)

        // 5. Semi-transparent stroke does NOT double-blend at corner vertex
        ctx.clearRect(0f, 0f, 180f, 90f)
        ctx.lineJoin = ImageBufferLineJoin.MITER
        ctx.miterLimit = 10f
        ctx.setStrokeColor(RgbaColor(200, 0, 0, 128))
        ctx.beginPath()
        ctx.moveTo(20f, 30f)
        ctx.lineTo(50f, 30f)
        ctx.lineTo(50f, 60f)
        ctx.stroke()
        expect(surface.getPixel(50, 30).a).toEqual(128)
        expect(surface.getPixel(35, 30).a).toEqual(128)

        surface.dispose()
    }
}
